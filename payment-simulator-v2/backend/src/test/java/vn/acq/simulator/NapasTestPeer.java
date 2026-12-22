package vn.acq.simulator;

import java.net.*;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import vn.acq.simulator.integration.iso8583.codec.*;
import vn.acq.simulator.integration.napas.*;
import vn.acq.simulator.integration.napas.dto.*;
import vn.acq.simulator.transaction.service.TransactionIsoSettings;
import static org.junit.jupiter.api.Assertions.*;

final class NapasTestPeer implements AutoCloseable {
    final ServerSocket server;
    final NapasConnectionManager manager;
    final List<Object> events=new CopyOnWriteArrayList<>();
    Socket peer;
    NapasTestPeer(boolean auto,int response,int echo,int frame,int idle) throws Exception {
        server=new ServerSocket(0,10,InetAddress.getLoopbackAddress());server.setSoTimeout(1500);
        manager=new NapasConnectionManager(new NapasConnectionProperties("127.0.0.1",server.getLocalPort(),auto,500,300,frame,response,echo,idle,9995),
            new TransactionIsoSettings("NAPAS_SIMULATOR_V1","999999",response),Clock.systemUTC(),events::add,(actor,action,outcome) -> {});
    }
    NapasTestPeer() throws Exception { this(false,1000,30000,500,5000); }
    void connect() throws Exception { manager.connect(ControlActor.serverScript());accept(); }
    void accept() throws Exception { peer=server.accept();peer.setSoTimeout(2000); }
    IsoMessage read() throws Exception { return new NapasCodec().decodeBody(IsoFraming.readBody(peer.getInputStream())); }
    void reply(IsoMessage request,String code) throws Exception {
        var fields=new TreeMap<Integer,String>();for(int n:List.of(7,11,32,70)) fields.put(n,request.text(n));fields.put(39,code);
        peer.getOutputStream().write(new NapasCodec().encodeFrame(IsoMessage.text("0810",fields,true)));peer.getOutputStream().flush();
    }
    void signon() throws Exception { var request=read();assertEquals("0800",request.mti());assertEquals("001",request.text(70));reply(request,"00");await(manager::ready); }
    static void await(BooleanSupplier predicate) throws Exception {
        long end=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(3);
        while(!predicate.getAsBoolean() && System.nanoTime()<end) Thread.sleep(5);
        assertTrue(predicate.getAsBoolean(),"bounded local transition");
    }
    @Override public void close() throws Exception { manager.close();if(peer!=null) peer.close();server.close(); }
}
