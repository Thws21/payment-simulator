package vn.acq.simulator;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import vn.acq.simulator.integration.napas.transport.FrameDecoder;
import static org.junit.jupiter.api.Assertions.*;

class TcpConnectionTest {
    @Test void asciiLengthExcludesHeaderAndHandlesSplitCoalescedFrames() {
        byte[] body="02000000000000000000".getBytes(StandardCharsets.US_ASCII),frame=FrameDecoder.frame(body,9995);
        assertEquals("0020",new String(frame,0,4,StandardCharsets.US_ASCII));
        var decoder=new FrameDecoder(9995);assertTrue(decoder.feed(ByteBuffer.wrap(Arrays.copyOf(frame,3))).isEmpty());
        byte[] tail=new byte[frame.length-3+frame.length];System.arraycopy(frame,3,tail,0,frame.length-3);System.arraycopy(frame,0,tail,frame.length-3,frame.length);
        var messages=decoder.feed(ByteBuffer.wrap(tail));assertEquals(2,messages.size());assertArrayEquals(body,messages.getFirst());assertFalse(decoder.hasPendingFrame());
    }
    @Test void boundsAreCheckedBeforeAllocationAndValidPrefixIsNotLost() {
        assertThrows(IllegalArgumentException.class, () -> new FrameDecoder(9995).feed(ByteBuffer.wrap("9996".getBytes(StandardCharsets.US_ASCII))));
        assertThrows(IllegalArgumentException.class, () -> FrameDecoder.frame(new byte[9996],9995));
        byte[] valid=FrameDecoder.frame(new byte[20],9995),combined=Arrays.copyOf(valid,valid.length+4);
        System.arraycopy("X020".getBytes(StandardCharsets.US_ASCII),0,combined,valid.length,4);
        var decoder=new FrameDecoder(9995);assertEquals(1,decoder.feed(ByteBuffer.wrap(combined)).size());assertThrows(IllegalArgumentException.class,decoder::throwIfFailed);
    }
}
