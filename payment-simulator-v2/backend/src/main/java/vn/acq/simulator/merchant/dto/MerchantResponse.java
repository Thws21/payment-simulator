package vn.acq.simulator.merchant.dto;

import java.util.UUID;
import java.time.Instant;

public record MerchantResponse(UUID id,String mid,String name,String mcc,String location,boolean active,Instant createdAt,Instant updatedAt) {}
