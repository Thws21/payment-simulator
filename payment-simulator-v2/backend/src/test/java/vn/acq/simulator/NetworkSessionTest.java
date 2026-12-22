package vn.acq.simulator;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import vn.acq.simulator.integration.iso8583.codec.*;
import vn.acq.simulator.integration.napas.dto.ControlActor;
import vn.acq.simulator.transaction.port.*;
import static org.junit.jupiter.api.Assertions.*;

class NetworkSessionTest {
    @Test void tcpConnectedIsNotReadyUntilMatchingSignonAndEchoUseOldValues() throws Exception {
        try(var lab=new NapasTestPeer(false,1000,120,500,5000)) {
            lab.connect();var signon=lab.read();assertFalse(lab.manager.ready());
            assertEquals(Set.of(7,11,32,70),signon.fields().keySet());assertEquals("001",signon.text(70));
            byte[] encoded=new NapasCodec().encodeBody(signon);
            assertTrue(new String(encoded,StandardCharsets.US_ASCII).startsWith("080082200001000000000400000000000000"));
            var mismatch=new TreeMap<Integer,String>();for(int n:List.of(7,11,32,70)) mismatch.put(n,signon.text(n));mismatch.put(11,"999999");mismatch.put(39,"00");
            lab.peer.getOutputStream().write(new NapasCodec().encodeFrame(IsoMessage.text("0810",mismatch,true)));
            NapasTestPeer.await(() -> "NETWORK_RESPONSE_MISMATCH".equals(lab.manager.snapshot().lastError()));assertFalse(lab.manager.ready());
            lab.reply(signon,"00");NapasTestPeer.await(lab.manager::ready);
            var echo=lab.read();assertEquals("301",echo.text(70));lab.reply(echo,"00");assertTrue(lab.manager.ready());
        }
    }
    @Test void signonTimeoutClosesWithoutRetryAndPartialFrameHasTotalDeadline() throws Exception {
        try(var lab=new NapasTestPeer(false,150,30000,500,5000)) {
            lab.connect();lab.read();NapasTestPeer.await(() -> "DISCONNECTED".equals(lab.manager.snapshot().status()));assertFalse(lab.manager.ready());
        }
        try(var lab=new NapasTestPeer(false,1000,30000,120,5000)) {
            lab.connect();lab.signon();lab.peer.getOutputStream().write('0');lab.peer.getOutputStream().flush();
            NapasTestPeer.await(() -> "DISCONNECTED".equals(lab.manager.snapshot().status()));assertEquals("FRAME_READ_TIMEOUT",lab.manager.snapshot().lastError());
        }
    }
    @Test void financialFrameHasBoundedWriteAndCallbacksAndCannotLazyConnect() throws Exception {
        try(var lab=new NapasTestPeer()) {
            var calls=new ArrayList<String>();var callbacks=new SendCallbacks() { public void beforeWrite() { calls.add("before"); } public void afterWrite() { calls.add("after"); } };
            var packet=new PreparedMessage("02000000000000000000".getBytes(StandardCharsets.US_ASCII));
            assertEquals(TransactionTransport.WriteState.NOT_SENT,lab.manager.send(packet,callbacks).state());assertTrue(calls.isEmpty());
            lab.connect();lab.signon();assertEquals(TransactionTransport.WriteState.WRITTEN,lab.manager.send(packet,callbacks).state());
            assertEquals(List.of("before","after"),calls);assertArrayEquals(packet.body(),IsoFraming.readBody(lab.peer.getInputStream()));
            lab.manager.disconnect(ControlActor.serverScript());NapasTestPeer.await(() -> "DISCONNECTED".equals(lab.manager.snapshot().status()));
            assertEquals(TransactionTransport.WriteState.NOT_SENT,lab.manager.send(packet,callbacks).state());assertEquals(2,calls.size());
        }
    }
    @Test void idleAndRejectedNetworkRepliesCloseWithoutRetry() throws Exception {
        try(var lab=new NapasTestPeer(false,1000,30000,500,150)) {
            lab.connect();lab.signon();NapasTestPeer.await(() -> "DISCONNECTED".equals(lab.manager.snapshot().status()));
            assertEquals("IDLE_READ_TIMEOUT",lab.manager.snapshot().lastError());
        }
        try(var lab=new NapasTestPeer()) {
            lab.connect();var signon=lab.read();lab.reply(signon,"D0");
            NapasTestPeer.await(() -> "DISCONNECTED".equals(lab.manager.snapshot().status()));assertEquals("NETWORK_REJECTED",lab.manager.snapshot().lastError());
        }
    }
    @Test @org.junit.jupiter.api.Timeout(15)
    void peerThatDoesNotReadCannotBlockWritesIndefinitely() throws Exception {
        try(var lab=new NapasTestPeer(false,2000,30000,1000,10000)) {
            lab.server.setReceiveBufferSize(1024);lab.connect();lab.signon();
            byte[] bytes=new byte[9995];Arrays.fill(bytes,(byte)'0');System.arraycopy("0200".getBytes(StandardCharsets.US_ASCII),0,bytes,0,4);
            var packet=new PreparedMessage(bytes);var callbacks=new SendCallbacks() { public void beforeWrite() {}public void afterWrite() {} };
            TransactionTransport.WriteEvidence last=null;long end=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(8);
            for(int i=0;i<2000 && System.nanoTime()<end;i++) { last=lab.manager.send(packet,callbacks);if(last.state()!=TransactionTransport.WriteState.WRITTEN) break; }
            assertNotNull(last);assertEquals(TransactionTransport.WriteState.SENT_UNKNOWN,last.state());assertEquals("WRITE_TIMEOUT",last.code());
        }
    }
}
