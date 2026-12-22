package vn.acq.simulator;

import jakarta.persistence.Entity;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class JpaMappingTest {
    static final List<String> ENTITIES = List.of("user.entity.User", "merchant.entity.Merchant",
        "terminal.entity.Terminal", "card.entity.TestCard", "submission.entity.Submission",
        "transaction.entity.Transaction", "transaction.entity.TransactionProcessing", "transaction.entity.TransactionResult",
        "journal.entity.SendAttempt", "journal.entity.Message", "journal.entity.Event",
        "review.entity.TransactionReview", "integration.napas.entity.StanCounter");

    @Test void buildsAllMappingsWithoutDatabaseAndKeepsSharedPrimaryKeys() throws Exception {
        var registry = new StandardServiceRegistryBuilder()
            .applySetting("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect")
            .applySetting("hibernate.boot.allow_jdbc_metadata_access", false).build();
        try {
            var sources = new MetadataSources(registry);
            for (String name : ENTITIES) {
                Class<?> type = Class.forName("vn.acq.simulator." + name);
                assertTrue(type.isAnnotationPresent(Entity.class));
                sources.addAnnotatedClass(type);
            }
            var metadata = sources.buildMetadata();
            assertEquals(13, metadata.getEntityBindings().size());
            for (String name : List.of("TransactionProcessing", "TransactionResult")) {
                var binding = metadata.getEntityBinding("vn.acq.simulator.transaction.entity." + name);
                assertEquals("transaction_id", binding.getIdentifier().getColumns().getFirst().getName());
                assertNotNull(binding.getProperty("transaction"));
            }
            try (var factory = metadata.buildSessionFactory()) {
                assertEquals(13, factory.getMetamodel().getEntities().size());
            }
        } finally { StandardServiceRegistryBuilder.destroy(registry); }
    }
}
