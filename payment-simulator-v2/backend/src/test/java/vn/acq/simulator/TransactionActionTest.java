package vn.acq.simulator;

import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import vn.acq.simulator.transaction.service.*;
import vn.acq.simulator.review.service.TransactionReviewService;
import vn.acq.simulator.transaction.dto.*;
import vn.acq.simulator.transaction.port.ValidatedResponse;

@Import({TransactionCommandAccess.class,CashResultService.class,ReversalService.class,TransactionReviewService.class})
abstract class TransactionActionTest extends TransactionDatabaseTest {
    @Autowired CashResultService cashResults;
    @Autowired ReversalService reversals;
    @Autowired TransactionReviewService reviews;
    @MockitoBean ReversalPolicy policy;
    UUID approved(String type) {
        UUID id=create(type.equals("CASH")?new CreateTransactionRequest("CASH",atm,card,"10000"):retail());
        UUID token=lifecycle.claim(id).orElseThrow().dispatchToken();begin(id,token);lifecycle.written(id,token,START);
        lifecycle.apply(id,response(id,"00",ValidatedResponse.Outcome.APPROVED,"a"),START.plusSeconds(1));return id;
    }
    void verifiedSyntheticPolicy() {
        // Tests override the policy to exercise both enabled and disabled behavior.
        org.mockito.Mockito.when(policy.verifiedFor(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.any())).thenReturn(true);
    }
    String key() {return UUID.randomUUID().toString();}
    void error(String code,org.junit.jupiter.api.function.Executable action) {org.junit.jupiter.api.Assertions.assertEquals(code,org.junit.jupiter.api.Assertions.assertThrows(vn.acq.simulator.common.api.ApiException.class,action).code());}
}
