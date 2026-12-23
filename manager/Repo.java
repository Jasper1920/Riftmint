import com.google.gson.*;
import com.sun.net.httpserver.HttpExchange;
import java.io.*;
import java.nio.file.*;
import java.net.*;
import java.net.http.*;
import java.security.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.zip.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardCopyOption.*;

final class Repo {
 static final Gson json=new GsonBuilder().disableHtmlEscaping().create();
 static final long MB=1L<<20;
 final Path dir,objects;
 final AtomicBoolean writing=new AtomicBoolean();
 volatile String progress="";
 volatile String result="";
 volatile String sessionKey="";
 record Asset(String sha256,long bytes,String sha1,long fingerprint,String side,boolean core,String modId){
  Asset update(String s,boolean c){return new Asset(sha256,bytes,sha1,fingerprint,s,c,modId);}
 }
 record Release(String version,String base,String notes,long time,TreeMap<String,Asset> files){}
 record Match(long project,long file,String url){}
 record Delta(String from,String to,TreeMap<String,Asset> add,TreeMap<String,Asset> change,TreeMap<String,String> remove,TreeMap<String,String> old,long bytes){}
 static class Index{
  String stable="",beta="";
  ArrayList<String> versions=new ArrayList<>();
  TreeMap<String,Match> cf=new TreeMap<>();
 }
 volatile Index idx;
 volatile Release draft;
 final Set<String> shared=new HashSet<>();
 Repo(Path d)throws Exception{
  dir=d;objects=d.resolve("objects");Files.createDirectories(objects);
  if(Files.exists(dir.resolve("shared.txt")))shared.addAll(Files.readAllLines(dir.resolve("shared.txt")));
  idx=load("index",Index.class);if(idx==null)idx=new Index();
  draft=load("draft",Release.class);
 }
 static void check(boolean ok,String msg)throws IOException{if(!ok)throw new IOException(msg);}
 <T>T load(String id,Class<T> c)throws IOException{
  Path f=dir.resolve(id+".json");if(!Files.exists(f))return null;
  try(var r=Files.newBufferedReader(f)){return json.fromJson(r,c);}
 }
 void save(String id,Object obj)throws IOException{
  Path f=dir.resolve(id+".json"),tmp=Files.createTempFile(dir,"meta-",".tmp");
  try{
   try(var w=Files.newBufferedWriter(tmp)){json.toJson(obj,w);}
   Files.move(tmp,f,ATOMIC_MOVE,REPLACE_EXISTING);
  }finally{Files.deleteIfExists(tmp);}
 }
 static String channel(String s)throws IOException{check(s.equals("stable")||s.equals("beta"),"渠道无效");return s;}
 String head(String s)throws IOException{return channel(s).equals("stable")?idx.stable:idx.beta;}
 Release version(String v)throws IOException{
  if(v.isEmpty())return new Release("","","",0,new TreeMap<>());
  check(idx.versions.contains(v),"找不到版本 "+v);
  return Objects.requireNonNull(load("v-"+v,Release.class));
 }
 Release getDraft()throws IOException{var r=draft;check(r!=null,"请先建立草稿");return r;}
 void stage(Release r)throws IOException{save("draft",r);draft=r;}
 void commit(Index next)throws IOException{save("index",next);idx=next;}
 Index copy(){var n=new Index();n.versions.addAll(idx.versions);n.cf.putAll(idx.cf);n.stable=idx.stable;n.beta=idx.beta;return n;}
 static String path(String raw)throws IOException{
  String p=raw.replace('\\','/');
  check(p.length()<=320&&!p.matches(".*[<>:\"|?*\\p{Cntrl}].*")&&!p.contains("\n")&&!p.contains("\r"),"文件名不合法");
  for(String a:p.split("/",-1))check(!a.isEmpty()&&!a.endsWith(".")&&!a.endsWith(" ")&&!a.matches("(?i)(nul|aux|prn|con|com[1-9]|lpt[1-9])(\\..*)?"),"拒绝危险路径 "+p);
  check(p.matches("(mods/[^/]+\\.jar|(config|defaultconfigs|kubejs|resourcepacks|shaderpacks|moonlight-global-datapacks)/.+)")&&!p.matches("(?i).*(\\.(exe|bat|cmd|ps1|vbs|lnk|dll|pem|key|db)|/(usercache|accounts|launcher_accounts|credentials)\\.json)$"),"不在资源允许范围内 "+p);
  return p;
 }
 static String side(String v)throws IOException{check(Set.of("both","server","client").contains(v),"资源类型无效");return v;}
 static boolean included(Asset a,String side){return a!=null&&(side.equals("both")||a.side.equals("both")||a.side.equals(side));}
 static Delta diff(Release a,Release b,String side){
  TreeMap<String,Asset> add=new TreeMap<>(),change=new TreeMap<>();
  TreeMap<String,String> remove=new TreeMap<>(),old=new TreeMap<>();long bytes=0;
  for(var e:b.files.entrySet()){
   var k=e.getKey();var v=e.getValue();if(!included(v,side))continue;
   var was=a.files.get(k);
   if(!included(was,side))add.put(k,v);
   else if(!was.sha256.equals(v.sha256)){change.put(k,v);old.put(k,was.sha256);}
   else continue;
   bytes+=v.bytes;
  }
  for(var e:a.files.entrySet())if(included(e.getValue(),side)&&!included(b.files.get(e.getKey()),side))remove.put(e.getKey(),e.getValue().sha256);
  return new Delta(a.version,b.version,add,change,remove,old,bytes);
 }
 static String hash(MessageDigest md){return HexFormat.of().formatHex(md.digest());}
 static int compact(byte[] b,int len){int n=0;for(int i=0;i<len;i++){byte v=b[i];if(v!=9&&v!=10&&v!=13&&v!=32)b[n++]=v;}return n;}
 static long fingerprint(Path f,int count)throws IOException{
  int h=1^count,m=0x5bd1e995,k=0,shift=0;
  byte[] b=new byte[65536];
  try(var in=Files.newInputStream(f)){
   for(int n;(n=in.read(b))!=-1;){
    n=compact(b,n);
    for(int i=0;i<n;i++){
     k|=(b[i]&255)<<shift;shift+=8;
     if(shift==32){k*=m;k^=k>>>24;k*=m;h=h*m^k;k=shift=0;}
    }
   }
  }
  if(shift>0)h=(h^k)*m;
  h^=h>>>13;h*=m;h^=h>>>15;return Integer.toUnsignedLong(h);
 }
 static String mod(Path f)throws IOException{
  try(var z=new ZipFile(f.toFile())){
   for(String entry:List.of("META-INF/neoforge.mods.toml","META-INF/mods.toml")){
    var e=z.getEntry(entry);if(e==null)continue;
    String toml=new String(z.getInputStream(e).readNBytes(131072),UTF_8);
    var m=java.util.regex.Pattern.compile("(?m)^\\s*modId\\s*=\\s*['\"]([\\w.-]+)['\"]").matcher(toml);
    if(m.find())return m.group(1);
   }
  }return "";
 }
 Path blob(String h){return objects.resolve(h.substring(0,2)).resolve(h);}
 Asset put(InputStream in,String name,String side,boolean core)throws Exception{
  Path tmp=Files.createTempFile(dir,"part-",".tmp");
  try{
   boolean jar=name.startsWith("mods/");long size=0;int norm=0;
   var sha=MessageDigest.getInstance("SHA-256");var one=MessageDigest.getInstance("SHA-1");
   try(var out=Files.newOutputStream(tmp)){
    byte[] b=new byte[65536];for(int n;(n=in.read(b))!=-1;){
     size+=n;check(size<=512*MB,"单文件超过 512 MiB");
     out.write(b,0,n);sha.update(b,0,n);if(jar){one.update(b,0,n);norm+=compact(b,n);}
    }
   }
   String h=hash(sha);Path dest=blob(h);Files.createDirectories(dest.getParent());
   String id=jar?mod(tmp):"";
   if(!Files.exists(dest)||Files.size(dest)!=size)Files.move(tmp,dest,ATOMIC_MOVE,REPLACE_EXISTING);
   return new Asset(h,size,jar?hash(one):"",jar?fingerprint(dest,norm):0,side,core,id);
  }finally{Files.deleteIfExists(tmp);}
 }
 String autoSide(String k){return shared.contains(k)||k.matches("mods/rift-[0-9].*|mods/polymorph-.*|kubejs/server_scripts/.*|config/rift-.*")?"both":"client";}
 void accept(TreeMap<String,Asset> files,String k,Asset a,boolean patch)throws IOException{
  if(!a.modId.isEmpty())for(var e:new ArrayList<>(files.entrySet())){
   if(!e.getKey().equals(k)&&e.getValue().modId.equals(a.modId)){
    check(patch,"重复的 Mod ID "+a.modId+"，请先移除旧文件");
    files.remove(e.getKey());a=a.update(e.getValue().side,e.getValue().core);
   }
  }
  files.put(k,a);
 }
 void ingest(Path file,String name,String mode,String base,String side)throws Exception{
  boolean full=mode.equals("full"),single=mode.equals("single");
  check(full||single||mode.equals("patch"),"未知导入方式");
  Release from=base.equals("@")?getDraft():version(base);
  var files=new TreeMap<>(from.files);
  if(full)files.clear();
  if(single){
   String k=path(name);try(var in=Files.newInputStream(file)){accept(files,k,put(in,k,side(side),true),true);}
  }else try(var z=new ZipFile(file.toFile())){
   check(z.size()<=12000,"压缩包文件过多");
   var manifest=z.getEntry("manifest.json");
   if(manifest!=null){
    var m=JsonParser.parseString(new String(z.getInputStream(manifest).readNBytes(2<<20),UTF_8)).getAsJsonObject();
    check(!m.has("files")||m.getAsJsonArray("files").isEmpty(),"请导入已含实际模组的客户端，不能用仅有 CF 索引的压缩包替换整包");
   }
   var entries=z.entries();int count=0;long bytes=0;var names=new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);var ids=new HashSet<String>();
   var del=z.getEntry("delete.txt");
   if(!full&&del!=null){
    check(del.getSize()<=262144,"删除清单过大");
    for(String raw:new String(z.getInputStream(del).readAllBytes(),UTF_8).replace("\ufeff","").split("\\R"))if(!raw.isBlank()&&!raw.startsWith("#"))files.remove(path(raw.trim()));
   }
   while(entries.hasMoreElements()){
    var e=entries.nextElement();if(e.isDirectory())continue;
    String k=e.getName().replace('\\','/').replaceFirst("^overrides/","");
    if(!k.contains("/")&&(k.endsWith(".txt")||k.equals("manifest.json")||k.equals("update.json")))continue;
    k=path(k);check(names.add(k),"重复文件 "+k);
    bytes+=e.getSize();check(bytes<=3072*MB&&e.getSize()>=0,"资源总量过大");
    if(count%20==0)progress="正在入库 "+count+" / "+z.size();
    var old=from.files.get(k);
    try(var in=z.getInputStream(e)){
     Asset a=put(in,k,old!=null?old.side:autoSide(k),old==null||old.core);
     check(a.modId.isEmpty()||ids.add(a.modId),"压缩包中存在重复模组 "+a.modId);
     accept(files,k,a,!full);
    }
    count++;
   }
   check(count>0||!full&&del!=null,"空压缩包");
   if(full)check(files.keySet().stream().anyMatch(p->p.startsWith("mods/")),"完整包中缺少模组");
  }
  check(files.size()<=12000&&files.keySet().stream().map(k->k.toLowerCase(Locale.ROOT)).distinct().count()==files.size(),"路径大小写冲突或文件过多");
  stage(new Release("@",from.version.equals("@")?from.base:from.version,"",System.currentTimeMillis(),files));
 }
 void publish(String v,String notes,String ch)throws Exception{
  channel(ch);check(v.matches("[0-9][a-zA-Z0-9._-]{0,39}")&&notes.length()<=3000,"版本号须以数字开头，说明不超过 3000 字");
  check(idx.versions.stream().noneMatch(t->t.equalsIgnoreCase(v)),"版本号已存在");
  var d=getDraft();check(!d.files.isEmpty(),"不能发布空资源库");
  for(var a:d.files.values())check(Files.size(blob(a.sha256))==a.bytes,"资源损坏，发布已取消");
  save("v-"+v,new Release(v,d.base,notes,System.currentTimeMillis(),d.files));
  var n=copy();n.versions.addFirst(v);
  if(ch.equals("stable"))n.stable=v;else n.beta=v;
  commit(n);draft=null;Files.deleteIfExists(dir.resolve("draft.json"));
 }
 String key()throws IOException{
  if(!sessionKey.isBlank())return sessionKey;
  String env=System.getenv("CURSEFORGE_API_KEY");if(env!=null)return env.trim();
  var p=dir.resolve("curseforge.key");return Files.exists(p)?Files.readString(p).trim():"";
 }
 static Match exact(Asset a,JsonObject file){
  if(file.get("fileFingerprint").getAsLong()!=a.fingerprint||file.get("fileLength").getAsLong()!=a.bytes)return null;
  for(var e:file.getAsJsonArray("hashes")){
   var h=e.getAsJsonObject();
   if(h.get("algo").getAsInt()==1&&h.get("value").getAsString().equalsIgnoreCase(a.sha1)){
    var u=file.get("downloadUrl");
    return new Match(file.get("modId").getAsLong(),file.get("id").getAsLong(),u==null||u.isJsonNull()?"":u.getAsString());
   }
  }return null;
 }
 void match(Release d)throws Exception{
  String key=key();check(!key.isBlank(),"请先配置 CurseForge API Key");
  var pending=d.files.values().stream().filter(a->!a.sha1.isEmpty()&&!a.modId.equals("rift")&&!idx.cf.containsKey(a.sha256)).toList();
  int found=0;
  for(int i=0;i<pending.size();i+=20){
   var batch=pending.subList(i,Math.min(i+20,pending.size()));progress="CF 精确匹配 "+i+" / "+pending.size();
   String body=json.toJson(Map.of("fingerprints",batch.stream().map(Asset::fingerprint).toList()));
   var req=HttpRequest.newBuilder(URI.create("https://api.curseforge.com/v1/fingerprints/432")).timeout(Duration.ofSeconds(25))
    .header("x-api-key",key).header("Content-Type","application/json").header("Accept","application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
   var res=Manager.client.send(req,HttpResponse.BodyHandlers.ofInputStream());
   try(var stream=res.body()){
    check(res.statusCode()!=401,"CF 401，密钥未通过认证。请确认已使用获批的第三方 API Key，并检查是否复制完整或已失效。");
    check(res.statusCode()==200,"CF 请求失败 HTTP "+res.statusCode()+"，已保留成功批次");
    var matches=JsonParser.parseReader(new InputStreamReader(stream,UTF_8)).getAsJsonObject().getAsJsonObject("data").getAsJsonArray("exactMatches");
    var next=copy();
    for(var e:matches){
     var file=e.getAsJsonObject().getAsJsonObject("file");
     for(var a:batch){var m=exact(a,file);if(m!=null){next.cf.put(a.sha256,m);found++;}}
    }
    commit(next);
   }
  }
  result="本次匹配 "+found+" 项，未命中 "+(pending.size()-found)+" 项";
 }
 Release select(String v)throws IOException{return v.equals("@")?getDraft():version(v);}
 Map<String,Object> summary()throws IOException{
  var i=idx;var d=draft;var list=new ArrayList<Object>();
  for(String v:i.versions){var r=version(v);list.add(Map.of("version",v,"base",r.base,"notes",r.notes,"time",r.time,"count",r.files.size()));}
  return Map.of("stable",i.stable,"beta",i.beta,"versions",list,"draft",d!=null,"base",d==null?"":d.base,"key",!key().isBlank(),"cf",i.cf);
 }
 void edit(String k,String side,boolean core,boolean remove)throws Exception{
  Release r=getDraft();var items=new TreeMap<>(r.files);var prev=items.remove(path(k));check(prev!=null,"资源不存在");
  if(!remove)items.put(k,prev.update(side(side),core));stage(new Release("@",r.base,"",System.currentTimeMillis(),items));
 }
 static String arg(Map<String,String> q,String k){return q.getOrDefault(k,"");}
 static Map<String,String> params(HttpExchange x){
  Map<String,String> q=new HashMap<>();
  for(String pair:Objects.toString(x.getRequestURI().getRawQuery(),"").split("&")){
   var a=pair.split("=",2);if(a.length==2)q.put(a[0],URLDecoder.decode(a[1],UTF_8));
  }return q;
 }
 void patch(HttpExchange x,Delta d)throws Exception{
  x.getResponseHeaders().set("Content-Type","application/zip");
  x.getResponseHeaders().set("Content-Disposition","attachment; filename=Riftmint-"+d.from+"-to-"+d.to+".zip");
  x.sendResponseHeaders(200,0);
  try(var z=new ZipOutputStream(x.getResponseBody())){
   z.setLevel(1);
   z.putNextEntry(new ZipEntry("update.json"));z.write(json.toJson(d).getBytes(UTF_8));z.closeEntry();
   z.putNextEntry(new ZipEntry("delete.txt"));z.write(String.join("\n",d.remove.keySet()).getBytes(UTF_8));z.closeEntry();
   for(var map:List.of(d.add,d.change))for(var e:map.entrySet()){
    z.putNextEntry(new ZipEntry(e.getKey()));Files.copy(blob(e.getValue().sha256),z);z.closeEntry();
   }
  }
 }
 void upload(HttpExchange x,Map<String,String> q)throws Exception{
  Path tmp=Files.createTempFile(dir,"upload-",".tmp");
  try{
   progress="正在接收资源";
   try(var in=x.getRequestBody();var out=Files.newOutputStream(tmp)){
    byte[] b=new byte[65536];long total=0;
    for(int n;(n=in.read(b))!=-1;){total+=n;check(total<=2048*MB,"上传上限 2 GiB");out.write(b,0,n);}
   }
   ingest(tmp,arg(q,"name"),arg(q,"mode"),arg(q,"base"),arg(q,"side"));
   result="已导入草稿";
   if(!key().isBlank())try{match(getDraft());}catch(Exception e){result="已入库，CF 匹配暂不可用，稍后可重试";}
  }finally{Files.deleteIfExists(tmp);}
 }
 void api(HttpExchange x,String op,boolean local)throws Exception{
  var q=params(x);String v=arg(q,"v"),from=arg(q,"from"),ch=q.getOrDefault("channel","stable"),s=side(q.getOrDefault("side","client"));
  boolean get=x.getRequestMethod().equals("GET");
  if(get&&op.equals("job")){out(x,Map.of("busy",writing.get(),"progress",progress,"result",result));return;}
  if(get&&op.equals("object")){
   String h=arg(q,"hash");check(h.matches("[0-9a-f]{64}")&&version(v).files.values().stream().anyMatch(a->a.sha256.equals(h)),"资源不在版本内");
   var f=blob(h);x.getResponseHeaders().set("Content-Type","application/octet-stream");x.sendResponseHeaders(200,Files.size(f));try(var stream=x.getResponseBody()){Files.copy(f,stream);}return;
  }
  if(get&&op.equals("patch")){patch(x,diff(version(from),version(v),s));return;}
  if(get&&op.equals("latest")){out(x,Map.of("version",head(ch),"channel",ch));return;}
  if(get&&op.equals("manifest")){
   var r=version(v);var files=new TreeMap<String,Asset>();var cf=new TreeMap<String,Match>();
   r.files.forEach((k,a)->{if(included(a,s)){files.put(k,a);var m=idx.cf.get(a.sha256);if(m!=null)cf.put(a.sha256,m);}});
   out(x,Map.of("version",r.version,"notes",r.notes,"files",files,"cf",cf));return;
  }
  check(local,"请从管理器操作");
  if(get){
   switch(op){
    case "summary"->out(x,summary());
    case "files"->out(x,select(v));
    case "diff"->out(x,diff(version(from),select(v),s));
    default->throw new IOException("未知查询");
   }return;
  }
  check(x.getRequestMethod().equals("POST")&&writing.compareAndSet(false,true),"有其他任务正在处理");
  try{
   progress="正在处理";result="";
   if(op.equals("upload"))upload(x,q);
   else{
    String text=new String(x.getRequestBody().readNBytes(16384),UTF_8);
    switch(op){
     case "create"->{var b=version(from);stage(new Release("@",from,"",System.currentTimeMillis(),b.files));}
     case "discard"->{Files.deleteIfExists(dir.resolve("draft.json"));draft=null;}
     case "edit"->edit(arg(q,"name"),s,"true".equals(q.get("core")),"true".equals(q.get("remove")));
     case "publish"->publish(v,text,ch);
     case "switch"->{check(!v.isEmpty(),"请选择版本");version(v);var n=copy();if(channel(ch).equals("stable"))n.stable=v;else n.beta=v;commit(n);}
     case "match"->{if(!text.isBlank()){check(text.trim().matches("[!-~]{8,256}"),"无效密钥");sessionKey=text.trim();}match(select(v));}
     case "forget"->sessionKey="";
     default->throw new IOException("未知操作");
    }
   }
   if(result.isEmpty())result="已保存";
   out(x,Map.of("result",result));
  }finally{progress="";writing.set(false);}
 }
 static void out(HttpExchange x,Object data)throws IOException{
  Dashboard.respond(x,200,"application/json",json.toJson(data).getBytes(UTF_8));
 }
}
