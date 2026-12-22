package vn.acq.simulator;

import java.net.SocketTimeoutException;
import org.junit.jupiter.api.Test;
import vn.acq.simulator.integration.napas.dto.ControlActor;
import static org.junit.jupiter.api.Assertions.*;

class ManualReconnectTest {
    @Test void defaultStartupDoesNothingAndExplicitConnectIsIdempotent() throws Exception {
        try(var lab=new NapasTestPeer()) {
            lab.manager.start();lab.server.setSoTimeout(100);assertThrows(SocketTimeoutException.class,lab.server::accept);
            lab.connect();assertEquals("NAPAS_CONTROL_NO_CHANGE",lab.manager.connect(ControlActor.serverScript()).code());lab.signon();
            lab.peer.close();NapasTestPeer.await(() -> "DISCONNECTED".equals(lab.manager.snapshot().status()));
            lab.server.setSoTimeout(180);assertThrows(SocketTimeoutException.class,lab.server::accept);
            lab.connect();lab.signon();assertTrue(lab.manager.ready());
        }
    }
    @Test void enabledStartupMakesOnlyOneAttempt() throws Exception {
        try(var lab=new NapasTestPeer(true,150,30000,500,5000)) {
            lab.manager.start();lab.manager.start();lab.accept();lab.read();
            NapasTestPeer.await(() -> "DISCONNECTED".equals(lab.manager.snapshot().status()));
            lab.server.setSoTimeout(200);assertThrows(SocketTimeoutException.class,lab.server::accept);
        }
    }
    @Test void oppositeCommandDuringConnectIsBusyAndStateEventsCanBeReadWithoutDeadlock() throws Exception {
        var entered=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);
        try(var server=new java.net.ServerSocket(0);var manager=new vn.acq.simulator.integration.napas.NapasConnectionManager(
            new vn.acq.simulator.integration.napas.NapasConnectionProperties("127.0.0.1",server.getLocalPort(),false,500,300,500,1000,30000,5000,9995),
            new vn.acq.simulator.transaction.service.TransactionIsoSettings("NAPAS_SIMULATOR_V1","999999",1000),java.time.Clock.systemUTC(),event -> {
                if(event instanceof vn.acq.simulator.integration.napas.NapasConnectionManager.ConnectionChanged change && "CONNECTING".equals(change.data().status())) {
                    entered.countDown();try { assertTrue(release.await(3,java.util.concurrent.TimeUnit.SECONDS)); } catch(InterruptedException e) { Thread.currentThread().interrupt(); }
                }
            },(actor,action,outcome) -> {});var tasks=java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var connect=tasks.submit(() -> manager.connect(ControlActor.serverScript()));
            try {
                assertTrue(entered.await(3,java.util.concurrent.TimeUnit.SECONDS));assertEquals("CONNECTING",manager.snapshot().status());
                assertEquals("NAPAS_CONTROL_BUSY",assertThrows(vn.acq.simulator.common.api.ApiException.class, () -> manager.disconnect(ControlActor.serverScript())).code());
                assertEquals("NAPAS_CONTROL_NO_CHANGE",manager.connect(ControlActor.serverScript()).code());
            } finally { release.countDown(); }
            assertEquals("NAPAS_CONNECT_REQUEST_ACCEPTED",connect.get(3,java.util.concurrent.TimeUnit.SECONDS).code());
        }
    }
}
