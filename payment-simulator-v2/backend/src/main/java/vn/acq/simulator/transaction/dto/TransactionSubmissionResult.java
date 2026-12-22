package vn.acq.simulator.transaction.dto;

/** Wrapper nội bộ chọn HTTP 202/200; controller chỉ trả data. */
public record TransactionSubmissionResult(boolean replayed,TransactionReceipt data) {}
