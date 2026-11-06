package vn.acq.simulator;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.acq.simulator.iso8583.*;

/** A real loopback ISO peer; scenarios live here, outside the application API. */
public final class LabTcpPeer implements AutoCloseable {
    private final ServerSocket listener;
    private final ExecutorService executor=Executors.newCachedThreadPool();
    private final Set<Socket> sockets=ConcurrentHashMap.newKeySet();
    private final BlockingQueue<String> scenarios=new LinkedBlockingQueue<>();
    public LabTcpPeer() {
        try {listener=new ServerSocket(0);executor.submit(()->{while(!listener.isClosed())try {var socket=listener.accept();sockets.add(socket);executor.submit(()->serve(socket));}catch(IOException e){if(!listener.isClosed())throw new UncheckedIOException(e);}});}
        catch(IOException e){throw new UncheckedIOException(e);}
    }
    public void next(String scenario){scenarios.add(scenario);}
    public UUID bind(JdbcTemplate db) {
        UUID id=UUID.randomUUID();
        db.update("INSERT INTO connection_versions(id,profile_id,environment,version_no,settings,created_by) SELECT ?,profile_id,environment,1000+(SELECT count(*) FROM connection_versions),settings||jsonb_build_object('port',?,'persistent',true,'responseTimeoutMs',200,'timeoutMs',1000),created_by FROM connection_versions WHERE id='60000000-0000-0000-0000-000000000012'",id,listener.getLocalPort());
        db.update("UPDATE active_configuration_bindings SET connection_version_id=?,message_template_version_id=CASE transaction_type WHEN 'RETAIL' THEN '70000000-0000-0000-0000-000000000012'::uuid WHEN 'CASH' THEN '70000000-0000-0000-0000-000000000013'::uuid ELSE '70000000-0000-0000-0000-000000000014'::uuid END WHERE environment='MOCK'",id);
        db.update("INSERT INTO reversal_configuration_bindings(environment,original_connection_version_id,message_template_version_id,reversal_policy_version_id,updated_by) SELECT environment,?,message_template_version_id,reversal_policy_version_id,updated_by FROM reversal_configuration_bindings WHERE original_connection_version_id='60000000-0000-0000-0000-000000000012'",id);
        return id;
    }
    private void serve(Socket socket) {
        try(socket) {
            socket.setSoTimeout(3000);var codec=new NapasCodec();
            while(!socket.isClosed()){byte[] prefix=socket.getInputStream().readNBytes(4);if(prefix.length!=4)return;
            var request=codec.decodeBody(socket.getInputStream().readNBytes(Integer.parseInt(new String(prefix,StandardCharsets.US_ASCII))));
            String scenario=scenarios.poll();if(scenario==null)scenario="APPROVED";
            if(scenario.equals("TIMEOUT")){Thread.sleep(400);continue;}
            if(scenario.equals("LATE"))Thread.sleep(300);
            Map<Integer,String> f=new TreeMap<>();for(int n:new int[]{2,3,4,7,11,12,13,18,32,37,41,49})f.put(n,request.text(n));
            f.put(5,request.text(4));f.put(9,"00000001");f.put(15,request.text(15)==null?request.text(13):request.text(15));f.put(38,"123456");f.put(39,scenario.equals("DECLINED")?"05":scenario.equals("UNKNOWN")?"91":"00");f.put(50,"704");f.put(63,"ACQ LAB");f.put(102,"000000000001");
            if(Set.of("300000","010000").contains(request.text(3))){String balances="0002704C0002500000000001704C000300000000";if(scenario.equals("ZERO_BALANCE"))balances="0002704C0000000000000001704C000000000000";if(scenario.equals("MALFORMED_BALANCE"))balances="INVALID";if(scenario.equals("OVERFLOW_BALANCE"))balances="0002704CE000000000000001704CE00000000000";if(scenario.equals("DECLINED"))balances="0".repeat(40);f.put(54,balances);}
            socket.getOutputStream().write(codec.encodeFrame(IsoMessage.text(request.mti().equals("0420")?"0430":"0210",f,true)));socket.getOutputStream().flush();}
        }catch(Exception e){if(!listener.isClosed())throw new RuntimeException(e);}finally{sockets.remove(socket);}
    }
    public void close(){try{listener.close();for(var socket:sockets)socket.close();}catch(IOException e){throw new UncheckedIOException(e);}executor.shutdownNow();}
}
