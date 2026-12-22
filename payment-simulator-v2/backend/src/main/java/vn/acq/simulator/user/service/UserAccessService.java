package vn.acq.simulator.user.service;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.acq.simulator.common.api.ApiException;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.user.repository.UserRepository;

@Service
@Transactional(readOnly=true)
public class UserAccessService {
    private final UserRepository users;
    public UserAccessService(UserRepository users) { this.users=users; }
    public Actor requireActive(UUID id) {
        var user=users.findById(id).filter(value -> "ACTIVE".equals(value.getStatus()))
            .orElseThrow(() -> new ApiException("AUTHENTICATION_REQUIRED"));
        return new Actor(user.getId(),user.getRole());
    }
    public boolean matchesActive(UUID id,long authVersion,String role) {
        return users.findById(id).filter(user -> "ACTIVE".equals(user.getStatus())
            && user.getAuthVersion()==authVersion && user.getRole().equals(role)).isPresent();
    }
    @Transactional
    public vn.acq.simulator.common.security.UserSummary lockActiveForCommand(UUID id) {
        var user=users.lockById(id).filter(value -> "ACTIVE".equals(value.getStatus()))
            .orElseThrow(() -> new ApiException("AUTHENTICATION_REQUIRED"));
        return new vn.acq.simulator.common.security.UserSummary(id,user.getUsername(),user.getDisplayName());
    }
}
