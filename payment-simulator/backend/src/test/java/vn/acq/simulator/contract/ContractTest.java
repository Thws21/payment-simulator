package vn.acq.simulator.contract;

import java.util.List;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import static org.assertj.core.api.Assertions.*;
import static vn.acq.simulator.contract.BindingProfile.*;
import static vn.acq.simulator.contract.ContractValidator.Readiness.*;

class ContractTest {
    private final ContractValidator validator = new ContractValidator();
    // Fixture cấu trúc của UC 00 / CN-01/02; địa chỉ private chỉ dùng unit test, không phải binding đã được cấp.
    static Leg leg(Framing framing, String remoteHost) {
        return new Leg("fixture-peer", TcpRole.CLIENT, new Endpoint("10.17.0.10", 18001),
                new Endpoint(remoteHost, 18002), framing, new Timeouts(1000, 5000, 15000),
                new Security("fixture-tls-policy-v1", "fixture-pin-mac-provider-v1", "fixture-security-approval-v1"),
                "fixture-ts-adapter-v1", "fixture-dialect-v1", "fixture-network-v1", "fixture-correlation-v1");
    }
    static Framing framing() {
        return new Framing("BINARY_BIG_ENDIAN", 2, false, true, "", "US-ASCII", "ASCII_HEX", 4096);
    }
    static BindingProfile profile(Leg first, Leg second) {
        return new BindingProfile("fixture-only", "1", true, first, second,
                "fixture-rc-mapping-v1", "fixture-independent-vectors-v1", "fixture-approval-v1");
    }
    @Test void missingFramingBlocksBinding() {
        var report = validator.validateContract(profile(leg(null, "10.17.0.11"), leg(framing(), "10.17.0.12")));
        assertThat(report.readiness()).isEqualTo(BLOCKED);
        assertThat(report.issues()).contains(new ContractValidator.Issue("acqNapas.framing", "MISSING"));
    }
    @ParameterizedTest
    @ValueSource(strings = {"TBD", "CHANGE_ME", "example.com", "napas.example.org", "<napas-host>",
            "0.0.0.0", "127.0.0.1", "localhost", "192.0.2.1", "198.51.100.20", "203.0.113.42"})
    void placeholderEndpointIsRejected(String host) {
        var report = validator.validateContract(profile(leg(framing(), host), leg(framing(), "10.17.0.12")));
        assertThat(report.readiness()).isEqualTo(BLOCKED);
        assertThat(report.issues()).contains(new ContractValidator.Issue("acqNapas.remoteEndpoint.host", "PLACEHOLDER"));
    }
    @ParameterizedTest
    @ValueSource(strings = {"0:0:0:0:0:0:0:1", "0000:0000:0000:0000:0000:0000:0000:0001",
            "0:0:0:0:0:0:0:0", "::", "::ffff:127.0.0.1", "::ffff:7f00:1", "::127.0.0.1",
            "2001:db8::7", "2001:0db8:0000:0000:0000:0000:0000:0007", "::ffff:192.0.2.1"})
    void equivalentLocalAndDocumentationAddressesAreRejected(String host) {
        var report = validator.validateContract(profile(leg(framing(), host), leg(framing(), "10.17.0.12")));
        assertThat(report.readiness()).isEqualTo(BLOCKED);
        assertThat(report.issues()).contains(new ContractValidator.Issue("acqNapas.remoteEndpoint.host", "PLACEHOLDER"));
    }
    @ParameterizedTest
    @ValueSource(strings = {"999.999.999.999", "256.17.0.11", "10.17.0", "127.1", "123456789",
            "fd00:::11", "fd00:17::1::11", "fd00:17:0:0:0:0:0:0:11", "::ffff:999.0.0.1",
            "-peer.internal", "peer-.internal", "peer..internal", "peer.internal:18002"})
    void malformedNumericAddressesAndDnsLabelsAreRejected(String host) {
        var report = validator.validateContract(profile(leg(framing(), host), leg(framing(), "10.17.0.12")));
        assertThat(report.readiness()).isEqualTo(BLOCKED);
        assertThat(report.issues()).contains(new ContractValidator.Issue("acqNapas.remoteEndpoint.host", "INVALID"));
    }
    @ParameterizedTest
    @ValueSource(strings = {"10.17.0.11", "fd00:17::11", "fd00:0017:0000:0000:0000:0000:0000:0011",
            "::ffff:10.17.0.11", "peer.acq.internal", "peer-1.acq.internal."})
    void declaredEndpointSyntaxDoesNotRequireDnsOrNetworkAccess(String host) {
        assertThat(validator.validateContract(profile(leg(framing(), host), leg(framing(), "10.17.0.12"))).readiness())
                .isEqualTo(READY);
    }
    @ParameterizedTest
    @CsvSource({"acqNapas.framing.lengthEncoding,N/A", "acqNapas.framing.bitmap,N/A",
            "acqNapas.framing.lengthEncoding,NA", "acqNapas.framing.bitmap,not specified",
            "acqNapas.security.transportRef,N/A", "acqNapas.security.messageProviderRef,none",
            "acqNapas.security.approvalRef,null", "approvalRef,pending", "goldenVectorsRef,unresolved",
            "responseCodeMappingRef,unspecified", "napasWay4.adapterRef,not applicable"})
    void unresolvedSentinelsNeverCompleteTheContract(String path, String sentinel) throws Exception {
        var report = validator.validateContract(withText(path, sentinel));
        assertThat(report.readiness()).isEqualTo(BLOCKED);
        assertThat(report.issues()).contains(new ContractValidator.Issue(path, "PLACEHOLDER"));
    }
    @Test void explicitPeerDialectNamesDoNotRequireInventedEncodingDefaults() throws Exception {
        var configured = withText("acqNapas.framing.lengthEncoding", "PEER_PRIVATE_LENGTH_V2");
        ObjectNode json = new ObjectMapper().valueToTree(configured);
        ((ObjectNode) json.path("acqNapas").path("framing")).put("bitmap", "PEER_BITMAP_V2");
        assertThat(validator.validateContract(new ObjectMapper().treeToValue(json, BindingProfile.class)).readiness()).isEqualTo(READY);
    }
    private BindingProfile withText(String path, String value) throws Exception {
        var mapper = new ObjectMapper();
        ObjectNode json = mapper.valueToTree(profile(leg(framing(), "10.17.0.11"), leg(framing(), "10.17.0.12")));
        var parts = path.split("\\.");
        ObjectNode parent = json;
        for (int i = 0; i < parts.length - 1; i++) parent = (ObjectNode) parent.path(parts[i]);
        parent.put(parts[parts.length - 1], value);
        return mapper.treeToValue(json, BindingProfile.class);
    }
    @Test void secondLegIsRequiredIndependently() {
        var report = validator.validateContract(profile(leg(framing(), "10.17.0.11"), null));
        assertThat(report.readiness()).isEqualTo(BLOCKED);
        assertThat(report.issues()).contains(new ContractValidator.Issue("napasWay4", "MISSING"));
    }
    @Test void completeFixtureIsContractReadyWithoutClaimingLiveConnectivity() {
        assertThat(validator.validateContract(profile(leg(framing(), "10.17.0.11"), leg(framing(), "10.17.0.12"))).readiness())
                .isEqualTo(READY);
    }
    @Test void reportIssuesAreImmutable() {
        var report = new ContractValidator.ValidationReport(BLOCKED, List.of(new ContractValidator.Issue("id", "MISSING")));
        assertThatThrownBy(() -> report.issues().clear()).isInstanceOf(UnsupportedOperationException.class);
    }
    @ParameterizedTest
    @ValueSource(strings = {"id", "version", "enabled", "responseCodeMappingRef", "goldenVectorsRef", "approvalRef",
            "acqNapas.logicalPeerId", "acqNapas.localRole", "acqNapas.localEndpoint", "acqNapas.remoteEndpoint.port",
            "acqNapas.framing.lengthEncoding", "acqNapas.framing.prefixBytes", "acqNapas.framing.lengthIncludesPrefix",
            "acqNapas.framing.lengthIncludesHeader", "acqNapas.framing.headerHex", "acqNapas.framing.charset",
            "acqNapas.framing.bitmap", "acqNapas.framing.maxFrameBytes", "acqNapas.timeouts.connectMillis",
            "acqNapas.timeouts.responseMillis", "acqNapas.timeouts.echoMillis", "acqNapas.security.transportRef",
            "acqNapas.security.messageProviderRef", "acqNapas.security.approvalRef", "napasWay4.adapterRef",
            "napasWay4.dialectRef", "napasWay4.networkManagementRef", "napasWay4.correlationRef"})
    void missingContractInputBlocksReadiness(String path) throws Exception {
        var mapper = new ObjectMapper();
        ObjectNode json = mapper.valueToTree(profile(leg(framing(), "10.17.0.11"), leg(framing(), "10.17.0.12")));
        var parts = path.split("\\.");
        ObjectNode parent = json;
        for (int i = 0; i < parts.length - 1; i++) parent = (ObjectNode) parent.path(parts[i]);
        parent.remove(parts[parts.length - 1]);
        assertThat(validator.validateContract(mapper.treeToValue(json, BindingProfile.class)).readiness()).isEqualTo(BLOCKED);
    }
}
