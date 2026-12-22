package vn.acq.simulator.transaction.dto;

import java.util.List;
import java.time.LocalDate;

/** Chỉ kết quả chuẩn hóa, không có số dư sổ cái hoặc dữ liệu thẻ. Parser nối ở Task8. */
public sealed interface InquiryResult permits InquiryResult.Balance,InquiryResult.Statement {
    String status();
    record Balance(String status,String availableBalanceMinor) implements InquiryResult {}
    record Statement(String status,List<Row> rows,String availableBalanceMinor) implements InquiryResult {
        public Statement { rows=rows==null?List.of():List.copyOf(rows);if(rows.size()>10) throw new IllegalArgumentException("Too many statement rows"); }
    }
    record Row(LocalDate date,String description,String direction,String amountMinor,String balanceMinor,String balanceStatus) {}
}
