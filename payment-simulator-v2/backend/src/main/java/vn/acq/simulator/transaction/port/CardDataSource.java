package vn.acq.simulator.transaction.port;

import java.util.UUID;

public interface CardDataSource {
    CardWireData forCard(UUID cardId);
}
