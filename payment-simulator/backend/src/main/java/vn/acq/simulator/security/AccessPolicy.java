package vn.acq.simulator.security;

import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import vn.acq.simulator.auth.CurrentUserService;
import vn.acq.simulator.common.exception.ApiException;

/** Quyền hệ thống ADMIN/TESTER; vai thu ngân/khách trên cùng trang demo không tạo phiên riêng. */
@Service
public class AccessPolicy {
    public enum Action { READ, MUTATE }
    private final JdbcTemplate db;
    private final CurrentUserService users;
    public AccessPolicy(JdbcTemplate db,CurrentUserService users){this.db=db;this.users=users;}
    public boolean canReadAll(UUID actor){
        users.requireActive(actor.toString());
        return "ADMIN".equals(db.queryForObject("SELECT role FROM app_users WHERE id=?",String.class,actor));
    }
    public void authorize(UUID actor,Map<String,Object> execution,Action action){
        boolean admin=canReadAll(actor);
        if(actor.equals(execution.get("requested_by"))||(action==Action.READ&&admin))return;
        // Giữ 404 như API cũ để không tiết lộ execution của actor khác có tồn tại.
        throw new ApiException(404,"EXECUTION_NOT_FOUND","Không tìm thấy giao dịch thuộc quyền truy cập");
    }
}
