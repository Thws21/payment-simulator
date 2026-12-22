package vn.acq.simulator.notification.dto;
import java.time.Instant;
import vn.acq.simulator.integration.napas.dto.NapasConnectionView;
public record NapasConnectionUpdated(String type,Instant occurredAt,NapasConnectionView data) {
    public NapasConnectionUpdated(NapasConnectionView data) {this("NAPAS_CONNECTION_UPDATED",data.checkedAt(),data);}
}
