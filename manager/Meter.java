package mintmeter;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.util.concurrent.*;
import java.net.*;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
@Mod(value="mintmeter",dist=Dist.DEDICATED_SERVER)
public class Meter {
 private volatile String tick="-1 -1 -1 -1 ";
 private long before;
 private int last;
 public Meter(){
  int port=Integer.getInteger("rift.meter",0);
  if(port<=0)return;
  NeoForge.EVENT_BUS.addListener(this::sample);
  Thread.ofPlatform().daemon().name("Riftmint telemetry").start(()->{
   try(var udp=new DatagramSocket()){
    var address=InetAddress.getByName("127.0.0.1");
    var mem=ManagementFactory.getMemoryMXBean();
    var os=(com.sun.management.OperatingSystemMXBean)ManagementFactory.getOperatingSystemMXBean();
    for(;;){
     var h=mem.getHeapMemoryUsage();
     String line=ProcessHandle.current().pid()+" "+h.getUsed()+" "+h.getMax()+" "+os.getProcessCpuLoad()+" "+tick;
     byte[] bytes=line.getBytes(StandardCharsets.UTF_8);
     udp.send(new DatagramPacket(bytes,bytes.length,address,port));Thread.sleep(1000);
    }
   }catch(Exception ignored){}
  });
 }
 private void sample(ServerTickEvent.Post e){
  var server=e.getServer();long now=System.nanoTime();int count=server.getTickCount();
  if(now-before<1000000000L)return;
  double tps=before==0?-1:Math.min(20,1e9*(count-last)/(now-before));
  before=now;last=count;
  tick=tps+" "+server.getAverageTickTimeNanos()/1e6+" "+server.getPlayerCount()+" "+server.getMaxPlayers()+" "+String.join(",",server.getPlayerNames());
 }
}
