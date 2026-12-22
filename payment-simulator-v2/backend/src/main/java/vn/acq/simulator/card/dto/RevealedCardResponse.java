package vn.acq.simulator.card.dto;

import java.util.UUID;

public record RevealedCardResponse(UUID id,String pan,String expiryYymm,String track2) {
    @Override public String toString() { return "RevealedCardResponse[redacted]"; }
}
