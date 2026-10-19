package vn.acq.simulator.auth;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import vn.acq.simulator.common.exception.ApiException;

@Service
public class CurrentUserService {
    private final JdbcTemplate db;
    public CurrentUserService(JdbcTemplate db){this.db=db;}
    public UUID requireActive(String subject){
        UUID id=UUID.fromString(subject);
        if(!Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM app_users WHERE id=? AND active)",Boolean.class,id)))
            throw new ApiException(401,"USER_DISABLED","Tài khoản không còn hoạt động");
        return id;
    }
}
