package vn.acq.simulator.profile;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import vn.acq.simulator.auth.CurrentUserService;
import vn.acq.simulator.common.EnvironmentValidator;

@RestController
@RequestMapping("/api/v1/master-data/profiles")
public class TestProfileController {
    private final JdbcTemplate db;
    private final CurrentUserService users;
    public TestProfileController(JdbcTemplate db,CurrentUserService users){this.db=db;this.users=users;}
    @GetMapping
    List<Map<String,Object>> profiles(@AuthenticationPrincipal Jwt jwt,@RequestParam String environment){
        users.requireActive(jwt.getSubject());EnvironmentValidator.requireValid(environment);
        return db.queryForList("""
            SELECT id,code,display_name AS "displayName",masked_identifier AS "maskedIdentifier"
            FROM test_profiles WHERE environment=? AND active ORDER BY code
            """,environment);
    }
}
