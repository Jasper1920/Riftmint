import java.util.*;
import java.util.zip.*;
import java.nio.file.*;
import java.io.*;
import java.security.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

// Applies only a trusted export, to a stopped instance. Never enumerate and prune unrelated files.
public final class PatchTool{
 static String sha(Path file)throws Exception{
  var md=MessageDigest.getInstance("SHA-256");
  try(var in=Files.newInputStream(file);var digest=new DigestInputStream(in,md)){digest.transferTo(OutputStream.nullOutputStream());}
  return Repo.hash(md);
 }
 static Path safe(Path root,String raw)throws Exception{
  String name=Repo.path(raw);Path cursor=root;
  for(String part:name.split("/")){
   cursor=cursor.resolve(part);
   if(Files.exists(cursor,NOFOLLOW_LINKS)){
    Repo.check(!Files.isSymbolicLink(cursor)&&cursor.toRealPath().equals(cursor),"不支持链接或重定向 "+name);
   }
  }
  return cursor;
 }
 static void run(Path instance,Path zip,boolean apply)throws Exception{
  var root=instance.toRealPath();
  Repo.check(Files.isDirectory(root.resolve("mods"),NOFOLLOW_LINKS),"请选择含 mods 文件夹的实例目录");
  try(var z=new ZipFile(zip.toFile())){
   var entry=z.getEntry("update.json");Repo.check(entry!=null&&entry.getSize()<8*Repo.MB,"缺少有效的更新清单");
   Repo.Delta d;
   try(var in=z.getInputStream(entry)){d=Repo.json.fromJson(new InputStreamReader(in,java.nio.charset.StandardCharsets.UTF_8),Repo.Delta.class);}
   Repo.check(!d.from().isEmpty(),"请使用明确的起始版本");
   var old=new TreeMap<>(d.old());old.putAll(d.remove());var incoming=new TreeMap<>(d.change());incoming.putAll(d.add());
   Repo.check(d.old().keySet().equals(d.change().keySet())&&old.size()==d.old().size()+d.remove().size()&&incoming.size()==d.change().size()+d.add().size(),"清单条目冲突");
   var paths=new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
   var names=new TreeSet<>(incoming.keySet());names.addAll(d.remove().keySet());
   long total=0;
   for(String name:names){
    Repo.check(paths.add(name)&&!name.contains("\\")&&!(d.remove().containsKey(name)&&incoming.containsKey(name)),"文件路径冲突");
    Path file=safe(root,name);
    if(old.containsKey(name))Repo.check(Files.isRegularFile(file,NOFOLLOW_LINKS)&&old.get(name).equals(sha(file)),"旧文件缺失或已修改，已中止 "+name);
    else Repo.check(!Files.exists(file,NOFOLLOW_LINKS),"本地文件已存在，已中止 "+name);
    if(incoming.containsKey(name)){
     var e=z.getEntry(name);Repo.check(e!=null&&e.getSize()==incoming.get(name).bytes()&&e.getSize()>=0&&e.getSize()<=512*Repo.MB,"补丁内容不完整 "+name);
     total+=e.getSize();Repo.check(total<=3072*Repo.MB,"补丁过大");
    }
   }
   var ids=new HashSet<String>();
   for(var a:incoming.values())if(!a.modId().isBlank())ids.add(a.modId());
   if(!ids.isEmpty())try(var list=Files.list(root.resolve("mods"))){
    for(var p:list.filter(f->f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")).toList()){
     if(old.containsKey("mods/"+p.getFileName()))continue;
     Repo.check(!Files.isSymbolicLink(p)&&!ids.contains(Repo.mod(p)),"检测到同 ID 的个人模组，请先核对 "+p.getFileName());
    }
   }
   System.out.println(d.from()+" -> "+d.to()+"   +"+d.add().size()+"   ~"+d.change().size()+"   -"+d.remove().size());
   if(!apply){System.out.println("仅预检，尚未改动实例");return;}
   var backup=Files.createTempDirectory(root,".rift-backup-");
   var staged=backup.resolve("staged");var saved=new ArrayList<String>();var installed=new ArrayList<String>();
   for(var name:incoming.keySet()){
    var f=staged.resolve(name);Files.createDirectories(f.getParent());
    try(var is=z.getInputStream(z.getEntry(name))){Files.copy(is,f);}
    Repo.check(sha(f).equals(incoming.get(name).sha256()),"新文件校验不符 "+name);
   }
   try{
    for(String name:old.keySet()){
     var dst=backup.resolve(name);Files.createDirectories(dst.getParent());
     var src=safe(root,name);Repo.check(sha(src).equals(old.get(name)),"操作中发现文件变化 "+name);
     Files.move(src,dst);saved.add(name);
    }
    for(String name:incoming.keySet()){
     var dst=safe(root,name);Files.createDirectories(dst.getParent());Files.move(staged.resolve(name),dst);installed.add(name);
    }
   }catch(Exception error){
    for(var name:installed.reversed())Files.move(root.resolve(name),staged.resolve(name));
    for(var name:saved.reversed())Files.move(backup.resolve(name),root.resolve(name));
    throw error;
   }
   System.out.println("应用完成，旧文件备份 "+backup);
  }
 }
 public static void main(String[] args)throws Exception{
  if(args.length<2)throw new IllegalArgumentException("PatchTool <实例目录> <增量 ZIP> [--apply]");
  run(Path.of(args[0]),Path.of(args[1]),args.length==3&&args[2].equals("--apply"));
 }
}
