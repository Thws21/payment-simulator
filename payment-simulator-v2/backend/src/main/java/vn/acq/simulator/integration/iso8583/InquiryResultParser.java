package vn.acq.simulator.integration.iso8583;

import java.time.*;
import java.util.*;
import org.springframework.stereotype.Component;
import vn.acq.simulator.transaction.dto.InquiryResult;

/** Layout source S2 tr.44–45/50–51. Không tự sửa dữ liệu, cắt dòng hoặc lấy lịch sử ACQ. */
@Component
public final class InquiryResultParser {
    public InquiryResult.Balance balance(boolean approved,String value) {
        if(!approved)return new InquiryResult.Balance("NOT_AVAILABLE",null);
        if(value==null || value.length()!=40)return new InquiryResult.Balance("INVALID",null);
        String account=value.substring(0,2);boolean overflow=false;String available=null;
        if(!Set.of("00","10","20").contains(account))return new InquiryResult.Balance("INVALID",null);
        try {
            for(int i=0;i<2;i++) {
                String block=value.substring(i*20,(i+1)*20);
                if(!block.matches(account+(i==0?"02":"01")+"704[CD](?:[0-9]{12}|E00000000000)"))throw new IllegalArgumentException();
                if(block.charAt(8)=='E') { overflow=true;continue; }
                String amount=minor(block.substring(8));
                if(i==0)available=block.charAt(7)=='D' && !amount.equals("0")?"-"+amount:amount;
            }
            return new InquiryResult.Balance(overflow?"OVERFLOW":"VALID",overflow?null:available);
        } catch(IllegalArgumentException invalid) { return new InquiryResult.Balance("INVALID",null); }
    }
    public InquiryResult.Statement statement(boolean approved,String value) {
        if(!approved)return statementStatus("NOT_AVAILABLE");
        if(value==null || value.length()<37 || (value.length()-37)%38!=0 || (value.length()-37)/38>10)return statementStatus("INVALID");
        int count=(value.length()-37)/38;String trailer=value.substring(count*38);
        if(!trailer.matches(" {20}[0-9]{16};"))return statementStatus("INVALID");
        try {
            String available=minor(trailer.substring(20,36));
            // G3 chưa có vector 0 dòng Issuer. Không có API/cờ Web tự nhận EMPTY.
            if(count==0)return statementStatus("BLOCKED_EMPTY");
            var rows=new ArrayList<InquiryResult.Row>();boolean overflow=false;
            for(int i=0;i<count;i++) {
                String row=value.substring(i*38,(i+1)*38);
                if(!row.matches("[0-9]{6} [ -~]{3}[CD] [0-9]{12} (?:[0-9]{12}|E00000000000)\r") || row.substring(7,10).isBlank())throw new IllegalArgumentException();
                var date=LocalDate.of(2000+Integer.parseInt(row.substring(0,2)),Integer.parseInt(row.substring(2,4)),Integer.parseInt(row.substring(4,6)));
                boolean over=row.charAt(25)=='E';overflow|=over;
                rows.add(new InquiryResult.Row(date,row.substring(7,10),row.substring(10,11),minor(row.substring(12,24)),over?null:minor(row.substring(25,37)),over?"OVERFLOW":"VALID"));
            }
            return new InquiryResult.Statement(overflow?"OVERFLOW":"VALID",rows,available);
        } catch(IllegalArgumentException|DateTimeException invalid) { return statementStatus("INVALID"); }
    }
    private InquiryResult.Statement statementStatus(String status) { return new InquiryResult.Statement(status,List.of(),null); }
    private static String minor(String wire) { long value=Long.parseLong(wire);if(value%100!=0)throw new IllegalArgumentException();return Long.toString(value/100); }
}
