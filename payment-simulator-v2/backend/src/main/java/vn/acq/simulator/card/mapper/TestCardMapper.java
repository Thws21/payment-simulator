package vn.acq.simulator.card.mapper;

import vn.acq.simulator.card.entity.TestCard;
import vn.acq.simulator.card.dto.TestCardResponse;

public final class TestCardMapper {
    private TestCardMapper() {}
    public static TestCardResponse response(TestCard card,String username) { return new TestCardResponse(card.getId(),card.getName(),card.getMaskedPan(),card.isActive(),card.getCreatedBy(),card.getCreatedAt(),card.getUpdatedAt(),card.getAssignedTesterId(),username); }
    public static String mask(String pan) { return "*".repeat(pan.length()-4)+pan.substring(pan.length()-4); }
}
