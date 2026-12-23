import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Dashboard {
 final Path root;
 final Repo repo;
 final DatagramSocket socket;
 final ArrayDeque<String> logs=new ArrayDeque<>(),history=new ArrayDeque<>();
 final String epoch=UUID.randomUUID().toString();
 long seq,startTime,metricAt,previousCpu,previousTime,sampled;
 Process game; BufferedWriter stdin;
 String state="off",players="",address="127.0.0.1:25565";
 int online=-1,max=10;boolean restart,closing;
 double cpu=-1,heap=-1,limit=8,tps=-1,mspt=-1;
 static final Pattern ansi=Pattern.compile("\u001b\\[[0-9;?]*[A-Za-z]");
 static final String LOOP="127.0.0.1";
 Dashboard(Path path)throws Exception{
  root=path.toRealPath();repo=new Repo(Manager.home.resolve("repository"));
  socket=new DatagramSocket(new InetSocketAddress(LOOP,0));
  Thread.ofPlatform().daemon().name("mint-meter").start(()->{
   byte[] b=new byte[8192];
   while(!socket.isClosed())try{
    var p=new DatagramPacket(b,b.length);socket.receive(p);
    readStats(new String(b,0,p.getLength(),UTF_8).split(" ",9));
   }catch(Exception ignored){}
  });
  Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().factory()).scheduleAtFixedRate(this::sample,0,1,TimeUnit.SECONDS);
  Runtime.getRuntime().addShutdownHook(new Thread(()->{
   Process child;
   synchronized(this){closing=true;restart=false;child=game;if(child!=null)try{send("stop");}catch(Exception ignored){}}
   if(child!=null)try{child.waitFor(90,TimeUnit.SECONDS);}catch(InterruptedException ignored){}
  }));
  log("管理器已就绪 · 等待启动游戏服务");
 }
 synchronized boolean allowClose(){if(game!=null)return false;closing=true;return true;}
 synchronized void readStats(String[] p){
  if(game==null||Long.parseLong(p[0])!=game.pid()||p.length!=9)return;
  heap=Long.parseLong(p[1])/1073741824d;limit=Long.parseLong(p[2])/1073741824d;
  tps=Double.parseDouble(p[4]);mspt=Double.parseDouble(p[5]);
  online=Integer.parseInt(p[6]);if(online>=0)max=Integer.parseInt(p[7]);
  players=p[8];metricAt=System.currentTimeMillis();
 }
 static String val(double v){return !Double.isFinite(v)||v<0?"null":Double.toString(Math.round(v*100)/100d);}
 synchronized void sample(){
  long now=System.currentTimeMillis();
  if(game==null)return;
  long total=game.info().totalCpuDuration().orElse(Duration.ZERO).toNanos(),time=System.nanoTime();
  if(previousTime!=0&&total>=previousCpu)cpu=Math.min(100,(total-previousCpu)*100d/(time-previousTime)/Runtime.getRuntime().availableProcessors());
  previousCpu=total;previousTime=time;
  if(now-metricAt>4500){heap=tps=mspt=-1;online=-1;players="";}
  sampled=now;
  history.add("["+now+","+val(cpu)+","+val(heap)+","+val(tps)+","+val(mspt)+"]");
  if(history.size()>600)history.remove();
 }
 static String q(String s){
  StringBuilder b=new StringBuilder("\"");
  for(int i=0;i<s.length();i++){char c=s.charAt(i);if(c=='"'||c=='\\')b.append('\\');b.append(c<32?' ':c);}
  return b.append('"').toString();
 }
 synchronized void log(String s){
  seq++;logs.add(q(s.length()>1800?s.substring(0,1800)+"…":s));if(logs.size()>900)logs.remove();
 }
 synchronized void launch()throws Exception{
  if(game!=null||closing)throw new IOException("实例正在运行或管理器正在退出");
  var props=new Properties();
  try(var in=Files.newInputStream(root.resolve("server.properties"))){props.load(in);}
  if(!LOOP.equals(props.getProperty("server-ip")))throw new IOException("预览仅允许回环地址 127.0.0.1");
  int port=Integer.parseInt(props.getProperty("server-port","25565"));address=LOOP+":"+port;
  try(var probe=new ServerSocket()){probe.bind(new InetSocketAddress(LOOP,port));}
  var bin=Path.of(System.getProperty("java.home"),"bin","java"+(File.separatorChar==92?".exe":""));
  String os=File.separatorChar==92?"win":"unix";
  String args="libraries/net/neoforged/neoforge/21.1.265/"+os+"_args.txt";
  if(!Files.isRegularFile(root.resolve(args)))throw new IOException("未找到 NeoForge 参数文件");
  var pb=new ProcessBuilder(bin.toString(),"@user_jvm_args.txt","-Drift.meter="+socket.getLocalPort(),"-Dstdout.encoding=UTF-8","-Dstderr.encoding=UTF-8","-Dlog4j.skipJansi=true","@"+args,"nogui");
  Process p=pb.directory(root.toFile()).redirectErrorStream(true).start();
  game=p;state="starting";restart=false;startTime=System.currentTimeMillis();previousTime=0;
  stdin=p.outputWriter(UTF_8);
  log("启动 NeoForge 21.1.265 · PID "+p.pid());
  Thread.ofPlatform().daemon().name("mint-stdout").start(()->{
   try(var r=p.inputReader(UTF_8)){
    String line;
    while((line=r.readLine())!=null){
     String clean=ansi.matcher(line).replaceAll("").strip();
     if(clean.isEmpty())continue;
     synchronized(this){
      if(state.equals("starting")&&clean.contains("Done (")&&clean.contains("For help"))state="online";
      if(clean.contains("Stopping server")&&!clean.contains("Exception"))state="stopping";
      log(clean);
     }
    }
   }catch(IOException e){log("读取控制台失败 "+e.getMessage());}
   try{int code=p.waitFor();synchronized(this){
    boolean again=restart&&code==0&&!closing;
    log("服务进程已退出 · 退出码 "+code);
    restart=false;state=code==0?"off":"error";game=null;stdin=null;
    online=-1;players="";heap=cpu=tps=mspt=-1;startTime=0;
    if(again)try{launch();}catch(Exception ex){log("重启失败 "+ex.getMessage());state="error";}
   }}catch(InterruptedException e){Thread.currentThread().interrupt();}
  });
 }
 void send(String text)throws IOException{stdin.write(text);stdin.newLine();stdin.flush();}
 synchronized void act(String op,String cmd)throws Exception{
  if(op.equals("start")){launch();return;}
  if(game==null||!game.isAlive()||state.equals("stopping"))throw new IOException("当前状态不允许该操作");
  if(op.equals("command")){
   cmd=cmd.strip().replaceFirst("^/","");
   if(cmd.isBlank()||cmd.length()>512||cmd.chars().anyMatch(Character::isISOControl))throw new IOException("请输入单行指令（最多 512 字符）");
   if(!state.equals("online"))throw new IOException("请等待服务器启动完成");
   if(cmd.matches("(?i)(minecraft:)?stop\\b.*"))throw new IOException("请使用停服按钮");
   send(cmd);log("> "+cmd);return;
  }
  if(!op.equals("stop")&&!op.equals("restart"))throw new IOException("未知操作");
  send("stop");restart=op.equals("restart");state="stopping";log(restart?"等待服务器保存世界后重启":"已请求安全停服，等待世界保存");
 }
 synchronized String data(long after,long last){
  int n=(int)Math.clamp(seq-after,0,logs.size());
  var lines=new StringJoiner(",");int skip=logs.size()-n;
  for(String line:logs)if(skip--<=0)lines.add(line);
  String series=last==0?String.join(",",history):last==sampled||history.isEmpty()?"":history.getLast();
  return "{\"epoch\":"+q(epoch)+",\"state\":"+q(state)+",\"pid\":"+(game==null?0:game.pid())+",\"started\":"+startTime+",\"now\":"+System.currentTimeMillis()+",\"online\":"+online+",\"max\":"+max+",\"players\":"+q(players)+",\"address\":"+q(address)+",\"cpu\":"+val(cpu)+",\"heap\":"+val(heap)+",\"limit\":"+val(limit)+",\"tps\":"+val(tps)+",\"mspt\":"+val(mspt)+",\"sample\":"+sampled+",\"seq\":"+seq+",\"lines\":["+lines+"],\"history\":["+series+"]}";
 }
 static void respond(HttpExchange x,int code,String mime,byte[] b)throws IOException{
  var h=x.getResponseHeaders();h.set("Content-Type",mime+"; charset=utf-8");h.set("Cache-Control","no-store");h.set("X-Content-Type-Options","nosniff");
  h.set("Content-Security-Policy","default-src 'self'; img-src 'self' data:; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'");
  x.sendResponseHeaders(code,b.length);try(var out=x.getResponseBody()){out.write(b);}
 }
 void handle(HttpExchange x)throws IOException{
  String expected=LOOP+":"+x.getLocalAddress().getPort(),url=x.getRequestURI().getPath();
  var h=x.getRequestHeaders();String origin=h.getFirst("Origin");
  if(!expected.equals(h.getFirst("Host"))||origin!=null&&!origin.equals("http://"+expected)||"cross-site".equals(h.getFirst("Sec-Fetch-Site"))){Manager.reply(x,403,"Forbidden",false);return;}
  try{
   if(url.startsWith("/repo/")){
    boolean local="1".equals(h.getFirst("X-Riftmint"))&&(x.getRequestMethod().equals("GET")||Objects.equals(origin,"http://"+expected));
    repo.api(x,url.substring(6),local);return;
   }
   if(url.startsWith("/api/")){
    if(!"1".equals(h.getFirst("X-Riftmint")))throw new IOException("无效请求");
    if(url.equals("/api/live")&&x.getRequestMethod().equals("GET")){
     String[] args=Objects.toString(x.getRequestURI().getQuery(),"0,0").split(",");
     respond(x,200,"application/json",data(Long.parseLong(args[0]),Long.parseLong(args[1])).getBytes(UTF_8));return;
    }
    if(!x.getRequestMethod().equals("POST")||!Objects.equals(origin,"http://"+expected))throw new IOException("需要本机管理页");
    byte[] b=x.getRequestBody().readNBytes(2049);if(b.length>2048)throw new IOException("指令过长");
    act(url.substring(5),new String(b,UTF_8));Manager.reply(x,200,"ok",false);return;
   }
   if(url.equals("/"))url="/index.html";
   String mime=switch(url){case "/index.html"->"text/html";case "/app.js","/repo.js"->"text/javascript";case "/style.css","/repo.css"->"text/css";case "/scape.svg"->"image/svg+xml";default->null;};
   if(mime==null){Manager.reply(x,404,"Not found",false);return;}
   try(var in=getClass().getResourceAsStream("/web"+url)){respond(x,200,mime,in.readAllBytes());}
  }catch(Exception e){Manager.reply(x,400,Objects.toString(e.getMessage(),"操作失败"),false);}
 }
}
