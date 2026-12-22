package vn.acq.simulator.merchant.mapper;

import vn.acq.simulator.merchant.entity.Merchant;
import vn.acq.simulator.merchant.dto.*;

public final class MerchantMapper {
    private MerchantMapper() {}
    public static MerchantResponse response(Merchant m) { return new MerchantResponse(m.getId(),m.getMid(),m.getName(),m.getMcc(),m.getLocation(),m.isActive(),m.getCreatedAt(),m.getUpdatedAt()); }
    public static MerchantSnapshot snapshot(Merchant m) { return new MerchantSnapshot(m.getId(),m.getMid(),m.getName(),m.getMcc(),m.isActive()); }
}
