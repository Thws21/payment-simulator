package vn.acq.simulator;

import java.math.BigInteger;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import vn.acq.simulator.notification.SnapshotCursor;

class SnapshotOrderingTest {
    @Test void perTransactionIdsBeyondJavascriptRangeAndStaleSnapshotsCannotMoveBackwards() {
        var cursor=new SnapshotCursor();var id=UUID.randomUUID();
        assertTrue(cursor.transaction(id,"9007199254740993"));assertFalse(cursor.transaction(id,"9007199254740992"));assertFalse(cursor.transaction(id,"9007199254740993"));
        assertTrue(cursor.transaction(id,"9007199254740994"));assertTrue(cursor.transaction(UUID.randomUUID(),"1"));
    }
    @Test void connectionSequenceHasIndependentRuntimeAndDoesNotUseFinancialEventId() {
        var cursor=new SnapshotCursor();String runtime=UUID.randomUUID().toString();
        assertTrue(cursor.connection(runtime,"9"));assertFalse(cursor.connection(runtime,"8"));assertFalse(cursor.connection(runtime,"9"));
        assertTrue(cursor.transaction(UUID.randomUUID(),"9007199254740993"));assertTrue(cursor.connection(runtime,"10"));
        assertTrue(cursor.connection(UUID.randomUUID().toString(),"1"));
    }
}
