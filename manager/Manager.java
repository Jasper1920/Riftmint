import com.sun.net.httpserver.*;
import java.net.*;
import java.net.http.*;
import java.io.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.time.*;
import java.security.SecureRandom;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;

public class Manager {
 static final Path home=Path.of(System.getProperty("rift.home",Path.of(System.getProperty("user.home"),".local","state","riftmint-manager").toString())).toAbsolutePath();
 static final Path info=home.resolve("session"),log=home.resolve("manager.log");
 static final String local="127.0.0.1";
 static final HttpClient client=HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).connectTimeout(Duration.ofSeconds(1)).build();
 record State(int port,String token,long pid,long started,String lan) {
  String url(){return "http://"+local+":"+port;}
  String line(){return port+" "+token+" "+pid+" "+started+" "+lan;}
 }
 static void reply(HttpExchange x,int code,String msg,boolean html)throws IOException{
  byte[] bytes=msg.getBytes(StandardCharsets.UTF_8);
  x.getResponseHeaders().set("Content-Type",(html?"text/html":"text/plain")+"; charset=utf-8");
  x.getResponseHeaders().set("Cache-Control","no-store");
  x.getResponseHeaders().set("Content-Security-Policy","default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'");
  x.sendResponseHeaders(code,bytes.length);
  try(var out=x.getResponseBody()){out.write(bytes);}
 }
 static String page(State s){
  long t=(System.currentTimeMillis()-s.started)/1000;
  return """
  <!doctype html><html lang="zh-CN"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
  <meta http-equiv="refresh" content="10"><title>点金造界 · 管理器</title>
  <style>body{background:#0b1522;color:#eef3f9;font:16px system-ui;margin:12vh auto;padding:22px;max-width:630px}small{color:#efc477;letter-spacing:3px}section{margin:28px 0;background:#152437;padding:26px;border-radius:16px}b{color:#6be7bf}p{color:#abc1d6;line-height:1.75}</style>
  <small>RIFTMINT　 /　 0.3.0</small><h1>点金造界 · 管理器</h1>
  <section><b>●　管理器运行中</b><p>已运行 %d 小时 %d 分钟 %d 秒</p></section>
  <p>当前为只读状态页。请启动管理器。</p></html>
  """.formatted(t/3600,t/60%60,t%60);
 }
 static void serve()throws Exception{
  try(var file=FileChannel.open(home.resolve("lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);var lock=file.tryLock()){
   if(lock==null)return;
   Files.deleteIfExists(info);
   String ip=Files.exists(home.resolve("lan.txt"))?Files.readString(home.resolve("lan.txt")).trim():"";
   HttpServer lan=null;
   if(!ip.isEmpty())try{
    if(!ip.matches("[0-9.]+")||!InetAddress.getByName(ip).isSiteLocalAddress())throw new IOException("Use a private IPv4 address");
    lan=HttpServer.create(new InetSocketAddress(ip,18765),8);
   }catch(IOException e){System.err.println("LAN disabled: "+e);}
   Path cfg=home.resolve("server.txt");
   Dashboard dash=Files.exists(cfg)?new Dashboard(Path.of(Files.readString(cfg).strip())):null;
   var srv=HttpServer.create(new InetSocketAddress(local,dash==null?0:18766),16);
   byte[] key=new byte[32];new SecureRandom().nextBytes(key);
   var s=new State(srv.getAddress().getPort(),HexFormat.of().formatHex(key),ProcessHandle.current().pid(),System.currentTimeMillis(),lan==null?"-":ip);
   var stop=new CountDownLatch(1);
   HttpHandler view=x->{
    if(!x.getRequestMethod().equals("GET")||!x.getRequestURI().getPath().equals("/")){reply(x,404,"Not found",false);return;}
    reply(x,200,page(s),true);
   };
   if(dash==null)srv.createContext("/",view);else srv.createContext("/",dash::handle);
   srv.createContext("/control",x->{
    String path=x.getRequestURI().getPath();
    if(!("Bearer "+s.token).equals(x.getRequestHeaders().getFirst("Authorization"))){reply(x,403,"Denied",false);return;}
    boolean quit=path.equals("/control/stop")&&x.getRequestMethod().equals("POST");
    if(!quit&&!(path.equals("/control/status")&&x.getRequestMethod().equals("GET"))){reply(x,404,"Not found",false);return;}
    if(quit&&dash!=null&&(dash.repo.writing.get()||!dash.allowClose())){reply(x,409,"Stop the game server first",false);return;}
    reply(x,200,Long.toString(s.pid),false);
    if(quit)stop.countDown();
   });
   if(lan!=null){lan.createContext("/",x->{if(!x.getRemoteAddress().getAddress().isSiteLocalAddress()){reply(x,403,"Denied",false);return;}view.handle(x);});lan.start();}
   var pool=new java.util.concurrent.ThreadPoolExecutor(3,3,15,TimeUnit.SECONDS,new java.util.concurrent.ArrayBlockingQueue<>(32),Thread.ofPlatform().daemon().factory(),new ThreadPoolExecutor.CallerRunsPolicy());
   pool.allowCoreThreadTimeOut(true);srv.setExecutor(pool);srv.start();
   try{
    Path tmp=Files.createTempFile(home,"state",".tmp");Files.writeString(tmp,s.line()); Files.move(tmp,info,StandardCopyOption.REPLACE_EXISTING);
    System.out.println(Instant.now()+" started "+s.pid);
    stop.await();
   }finally{srv.stop(0);if(lan!=null)lan.stop(0);Files.deleteIfExists(info);System.out.println(Instant.now()+" stopped "+s.pid);}
  }
 }
 static boolean call(State s,boolean stop)throws Exception{
  var b=HttpRequest.newBuilder(URI.create(s.url()+"/control/"+(stop?"stop":"status"))).timeout(Duration.ofSeconds(2)).header("Authorization","Bearer "+s.token);
  if(stop)b.POST(HttpRequest.BodyPublishers.noBody());
  var r=client.send(b.build(),HttpResponse.BodyHandlers.ofString());
  return r.statusCode()==200&&r.body().equals(Long.toString(s.pid));
 }
 static State state(){
  try{
   var v=Files.readString(info).trim().split(" ");
   var s=new State(Integer.parseInt(v[0]),v[1],Long.parseLong(v[2]),Long.parseLong(v[3]),v[4]);
   return call(s,false)?s:null;
  }catch(Exception e){return null;}
 }
 static State start()throws Exception{
  var existing=state();if(existing!=null)return existing;
  boolean win=File.separatorChar==92;
  var exe=Path.of(System.getProperty("java.home"),"bin",win?"javaw.exe":"java");
  var jar=Path.of(Manager.class.getProtectionDomain().getCodeSource().getLocation().toURI());
  var p=new ProcessBuilder(exe.toString(),"-Xms8m","-Xmx48m","-XX:+UseSerialGC","-XX:TieredStopAtLevel=1","-Djava.awt.headless=true","-Drift.home="+home,"-jar",jar.toString(),"serve").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile())).start();
  p.getOutputStream().close();
  for(int i=0;i<80;i++){Thread.sleep(125);State s=state();if(s!=null)return s;}
  throw new IOException("服务未就绪，请查看 "+log);
 }
 static void stop()throws Exception{
  var s=state();if(s==null)return;
  if(!call(s,true))throw new IOException("请等待发布完成，并在网页停止游戏服务器，再关闭管理器。");
  for(int i=0;i<60;i++){Thread.sleep(100);if(!Files.exists(info)&&ProcessHandle.of(s.pid).isEmpty())return;}
  if(Files.exists(info))throw new IOException("等待退出超时，请查看日志");
 }
 static final ExecutorService work=Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().factory());
 static class Panel extends JFrame {
  JLabel status=new JLabel("正在检查服务"),details=new JLabel(" "),address=new JLabel(" ");
  JButton toggle=new JButton("启动管理器"),restart=new JButton("重启"),open=new JButton("管理网页");
  boolean busy,online;
  void run(String op){
   if(busy)return;
   busy=true;
   if(!op.isEmpty()){status.setText("正在处理…");toggle.setEnabled(false);restart.setEnabled(false);open.setEnabled(false);}
   work.submit(()->{
    try{
     if(op.equals("restart")||op.equals("stop"))stop();
     State s=op.equals("start")||op.equals("restart")?start():state();
     if(s!=null&&op.equals("open"))Desktop.getDesktop().browse(URI.create(s.url()));
     SwingUtilities.invokeLater(()->showState(s));
    }catch(Exception e){SwingUtilities.invokeLater(()->{showState(state());JOptionPane.showMessageDialog(this,e.getMessage(),"操作失败",JOptionPane.ERROR_MESSAGE);});}
   });
  }
  void showState(State s){
   busy=false;online=s!=null;
   status.setText(online?"●  管理器运行中":"○  管理器已停止");
   status.setForeground(new Color(online?0x60e6be:0xf0c578));
   details.setText(online?"PID "+s.pid+"     已运行 "+(System.currentTimeMillis()-s.started)/1000+" 秒":"游戏服务仍由 MCSM 管理");
   address.setText(!online?" ":s.lan.equals("-")?"管理页    "+s.url():"局域网只读页    http://"+s.lan+":18765");
   toggle.setEnabled(true);toggle.setText(online?"停止管理器":"启动管理器");restart.setEnabled(online);open.setEnabled(online);
  }
  Panel(){
   super("点金造界 · 服务管理器");setDefaultCloseOperation(DISPOSE_ON_CLOSE);
   var body=new JPanel();body.setLayout(new BoxLayout(body,BoxLayout.Y_AXIS));body.setBackground(new Color(0x101d2c));body.setBorder(BorderFactory.createEmptyBorder(24,26,24,26));
   for(var label:new JLabel[]{new JLabel("R I F T M I N T     /     0.3.0"),status,details,address,new JLabel("关闭窗口后，管理器会继续运行。")}){
    label.setForeground(new Color(body.getComponentCount()==0?0xecc478:0xc0d0e0));
    label.setFont(new Font("Dialog",label==status?Font.BOLD:Font.PLAIN,label==status?23:14));
    body.add(label);body.add(Box.createVerticalStrut(13));
   }
   var buttons=new JPanel(new FlowLayout(FlowLayout.LEFT,6,0));buttons.setOpaque(false);buttons.setAlignmentX(0);
   for(var b:new JButton[]{open,restart,toggle}){buttons.add(b);b.setEnabled(false);}
   body.add(buttons);setContentPane(body);
   open.addActionListener(e->run("open"));restart.addActionListener(e->run("restart"));toggle.addActionListener(e->run(online?"stop":"start"));
   pack();setSize(Math.max(440,getWidth()),getHeight());setLocationRelativeTo(null);setVisible(true);
   var timer=new javax.swing.Timer(2000,e->run(""));timer.start();
   addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){timer.stop();}});
   run("start");
  }
 }
 public static void main(String[] args)throws Exception{
  Files.createDirectories(home);
  if(args.length==1&&args[0].equals("web")){
   State s=start(); Desktop.getDesktop().browse(URI.create(s.url()));return;
  }
  if(args.length==0){SwingUtilities.invokeLater(Panel::new);return;}
  switch(args[0]){
   case "serve"->serve();
   case "test"->{
    var a=start();if(start().pid!=a.pid)throw new AssertionError();
    var bad=new State(a.port,"invalid",a.pid,a.started,a.lan);
    if(call(bad,true)||state()==null)throw new AssertionError();
    var view=client.send(HttpRequest.newBuilder(URI.create(a.url())).build(),HttpResponse.BodyHandlers.ofString());
    if(view.statusCode()!=200||!view.body().contains("管理器运行中"))throw new AssertionError();
    stop();var b=start();if(b.pid==a.pid)throw new AssertionError();stop();if(state()!=null)throw new AssertionError();
    System.out.println("PASS status, duplicate start, unauthorized stop, restart, shutdown");
   }
   default->throw new IllegalArgumentException();
  }
 }
}
