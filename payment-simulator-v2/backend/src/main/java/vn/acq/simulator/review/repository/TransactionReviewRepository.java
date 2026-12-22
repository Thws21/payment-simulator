package vn.acq.simulator.review.repository;

import java.util.UUID;
import java.util.List;
import java.util.Optional;
import org.springframework.data.repository.Repository;
import vn.acq.simulator.review.entity.TransactionReview;

public interface TransactionReviewRepository extends Repository<TransactionReview, UUID> {
    <S extends TransactionReview> S save(S entity);
    Optional<TransactionReview> findById(UUID id);
    List<TransactionReview> findByTransactionIdOrderByCreatedAtAscIdAsc(UUID transactionId);
}
