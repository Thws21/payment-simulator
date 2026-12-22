package vn.acq.simulator.terminal.mapper;

import java.util.List;
import vn.acq.simulator.merchant.dto.MerchantSnapshot;
import vn.acq.simulator.terminal.entity.Terminal;
import vn.acq.simulator.terminal.dto.*;

public final class TerminalMapper {
    private TerminalMapper() {}
    public static List<String> supported(String type) {
        return "POS".equals(type)?List.of("RETAIL","BALANCE_INQUIRY"):List.of("CASH","BALANCE_INQUIRY","MINI_STATEMENT");
    }
    public static TerminalResponse response(Terminal t,MerchantSnapshot m) {
        return new TerminalResponse(t.getId(),t.getName(),t.getTerminalType(),t.getTid(),m,t.getOperatorName(),t.getAcceptorId(),
            m==null?t.getMcc():m.mcc(),t.getLocation(),t.isActive(),t.isActive() && (m==null || m.active()),supported(t.getTerminalType()),t.getCreatedAt(),t.getUpdatedAt());
    }
    public static TerminalSnapshot snapshot(Terminal t,MerchantSnapshot m) {
        return new TerminalSnapshot(t.getId(),t.getTerminalType(),t.getName(),t.getTid(),m,t.getOperatorName(),t.getAcceptorId(),m==null?t.getMcc():m.mcc(),t.getLocation());
    }
}
