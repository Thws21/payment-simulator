package vn.acq.simulator.contract;

import org.springframework.boot.context.properties.ConfigurationProperties;

// Hợp đồng ngoài hệ thống tách khỏi các profile lab đang hoạt động; chỉ giữ tham chiếu, không giữ khóa.
@ConfigurationProperties("acq.integration-contract")
public record BindingProfile(String id, String version, boolean enabled, Leg acqNapas, Leg napasWay4,
        String responseCodeMappingRef, String goldenVectorsRef, String approvalRef) {
    public enum TcpRole { CLIENT, SERVER }
    public record Endpoint(String host, Integer port) {}
    public record Framing(String lengthEncoding, Integer prefixBytes, Boolean lengthIncludesPrefix,
            Boolean lengthIncludesHeader, String headerHex, String charset, String bitmap, Integer maxFrameBytes) {}
    public record Timeouts(Integer connectMillis, Integer responseMillis, Integer echoMillis) {}
    public record Security(String transportRef, String messageProviderRef, String approvalRef) {}
    // local là ACQ ở chặng đầu, NAPAS ở chặng sau; role không quyết định chiều nghiệp vụ.
    public record Leg(String logicalPeerId, TcpRole localRole, Endpoint localEndpoint, Endpoint remoteEndpoint,
            Framing framing, Timeouts timeouts, Security security, String adapterRef, String dialectRef,
            String networkManagementRef, String correlationRef) {}
}
