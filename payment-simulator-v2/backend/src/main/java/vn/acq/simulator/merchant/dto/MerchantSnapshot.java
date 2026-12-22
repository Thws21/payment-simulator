package vn.acq.simulator.merchant.dto;

import java.util.UUID;

public record MerchantSnapshot(UUID id,String mid,String name,String mcc,boolean active) {}
