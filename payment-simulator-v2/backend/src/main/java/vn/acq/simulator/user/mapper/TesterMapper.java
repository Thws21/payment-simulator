package vn.acq.simulator.user.mapper;

import vn.acq.simulator.user.entity.User;
import vn.acq.simulator.user.dto.TesterResponse;

public final class TesterMapper {
    private TesterMapper() {}
    public static TesterResponse response(User user) {
        return new TesterResponse(user.getId(),user.getUsername(),user.getDisplayName(),user.getRole(),user.getStatus(),
            user.getCreatedBy(),user.getCreatedAt(),user.getUpdatedAt(),user.getDeletedAt());
    }
}
