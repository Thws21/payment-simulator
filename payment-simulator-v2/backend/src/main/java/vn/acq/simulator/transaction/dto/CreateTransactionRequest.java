package vn.acq.simulator.transaction.dto;

import java.util.UUID;
import java.util.List;
import vn.acq.simulator.common.api.ApiException;

public record CreateTransactionRequest(String transactionType,UUID terminalId,UUID testCardId,
        @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using=CreateTransactionRequest.AmountDeserializer.class) String amountMinor) {
    public static final class AmountDeserializer extends com.fasterxml.jackson.databind.JsonDeserializer<String> {
        @Override public String deserialize(com.fasterxml.jackson.core.JsonParser parser,com.fasterxml.jackson.databind.DeserializationContext context) throws java.io.IOException {
            if(!parser.hasToken(com.fasterxml.jackson.core.JsonToken.VALUE_STRING))
                throw com.fasterxml.jackson.databind.JsonMappingException.from(parser,"amountMinor must be a JSON string");
            return parser.getText();
        }
    }
    public CreateTransactionRequest {
        if(transactionType==null || !List.of("RETAIL","CASH","BALANCE_INQUIRY","MINI_STATEMENT").contains(transactionType)
                || terminalId==null || testCardId==null) throw new ApiException("INVALID_REQUEST");
        boolean financial=List.of("RETAIL","CASH").contains(transactionType);
        if(financial) {
            if(amountMinor==null || !amountMinor.matches("[0-9]{1,30}")) throw new ApiException("INVALID_REQUEST");
            amountMinor=new java.math.BigInteger(amountMinor).toString();
        } else if(amountMinor!=null) throw new ApiException("INVALID_REQUEST");
    }
}
