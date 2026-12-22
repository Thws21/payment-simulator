package vn.acq.simulator.config;
import javax.sql.DataSource;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
@RestController
public class HealthController {
 private final DataSource database;private final org.springframework.boot.availability.ApplicationAvailability availability;
 public HealthController(DataSource database,org.springframework.boot.availability.ApplicationAvailability availability){this.database=database;this.availability=availability;}
 @GetMapping("/healthz") public ResponseEntity<?> health(){
   if(availability.getReadinessState()!=org.springframework.boot.availability.ReadinessState.ACCEPTING_TRAFFIC)return ResponseEntity.status(503).body(Map.of("status","STARTING"));
   try(var connection=database.getConnection();var statement=connection.createStatement()){
     statement.setQueryTimeout(2);statement.execute("SELECT 1");return ResponseEntity.ok(Map.of("status","UP"));
   }catch(Exception unavailable){return ResponseEntity.status(503).body(Map.of("status","DOWN"));}
 }
}
