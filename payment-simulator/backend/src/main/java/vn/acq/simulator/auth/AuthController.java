package vn.acq.simulator.auth;

import vn.acq.simulator.common.exception.ApiException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final JdbcTemplate db;
    private final PasswordEncoder passwords;
    private final JwtEncoder encoder;
    private final String dummyHash;
    public AuthController(JdbcTemplate db, PasswordEncoder passwords, JwtEncoder encoder) {
        this.db=db; this.passwords=passwords; this.encoder=encoder;
        this.dummyHash=passwords.encode(UUID.randomUUID().toString());
    }
    public record Login(@NotBlank @Size(max=100) String username,
                        @NotBlank @Pattern(regexp=PasswordPolicy.PATTERN, message=PasswordPolicy.MESSAGE) String password) {}
    @PostMapping("/login")
    public Map<String,Object> login(@Valid @RequestBody Login request) {
        // Bỏ khoảng trắng ở hai đầu tên đăng nhập; giữ nguyên mật khẩu người dùng nhập.
        String username=request.username().strip();
        var users=db.queryForList("SELECT id,username,password_hash,role,active FROM app_users WHERE username=?",username);
        var user=users.isEmpty()?null:users.getFirst();
        String hash=user==null?dummyHash:user.get("password_hash").toString();
        if (!passwords.matches(request.password(),hash) || user==null || !Boolean.TRUE.equals(user.get("active")))
            throw new ApiException(401,"INVALID_CREDENTIALS","Tài khoản hoặc mật khẩu không hợp lệ");
        Instant now=Instant.now();
        var claims=JwtClaimsSet.builder().issuer("acq-simulator").subject(user.get("id").toString())
            .issuedAt(now).expiresAt(now.plusSeconds(3600)).claim("role",user.get("role")).build();
        String token=encoder.encode(JwtEncoderParameters.from(
            JwsHeader.with(MacAlgorithm.HS256).build(),claims)).getTokenValue();
        return Map.of("accessToken",token,"tokenType","Bearer","expiresIn",3600,
            "user",Map.of("id",user.get("id"),"username",user.get("username"),"role",user.get("role")));
    }
    @Bean ApplicationRunner bootstrap(@Value("${acq.bootstrap-password:}") String password) {
        return args -> {
            // Chỉ thiết lập mật khẩu cho tài khoản demo chưa khởi tạo; không reset khi restart.
            if (!password.isEmpty()) {
                if(!PasswordPolicy.valid(password))
                    throw new IllegalStateException(PasswordPolicy.MESSAGE);
                db.update("UPDATE app_users SET password_hash=? WHERE password_hash='!BOOTSTRAP_REQUIRED!'",
                    passwords.encode(password));
            }
        };
    }
}
