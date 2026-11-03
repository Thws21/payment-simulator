package vn.acq.simulator.contract;

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;

@Component
public class ContractValidator {
    public enum Readiness { READY, BLOCKED }
    public record Issue(String path, String code) {}
    public record ValidationReport(Readiness readiness, List<Issue> issues) {
        public ValidationReport { issues = List.copyOf(issues); }
    }
    public ValidationReport validateContract(BindingProfile profile) {
        var check = new Check();
        if (check.present(profile, "profile")) {
            check.text(profile.id(), "id");
            check.text(profile.version(), "version");
            if (!profile.enabled()) check.issue("enabled", "DISABLED");
            check.leg(profile.acqNapas(), "acqNapas");
            check.leg(profile.napasWay4(), "napasWay4");
            check.text(profile.responseCodeMappingRef(), "responseCodeMappingRef");
            check.text(profile.goldenVectorsRef(), "goldenVectorsRef");
            check.text(profile.approvalRef(), "approvalRef");
        }
        return new ValidationReport(check.issues.isEmpty() ? Readiness.READY : Readiness.BLOCKED, check.issues);
    }
    private static final class Check {
        private final List<Issue> issues = new ArrayList<>();
        void issue(String path, String code) { issues.add(new Issue(path, code)); }
        boolean present(Object value, String path) {
            if (value != null) return true;
            issue(path, "MISSING"); return false;
        }
        boolean text(String value, String path) {
            if (value == null || value.isBlank()) { issue(path, "MISSING"); return false; }
            String normalized = value.trim().toLowerCase(Locale.ROOT);
            if (normalized.matches(".*(tbd|todo|placeholder|change[-_ ]?me|unknown|unconfirmed|unset|<|>|\\$\\{).*")) {
                issue(path, "PLACEHOLDER"); return false;
            }
            return true;
        }
        void positive(Integer value, String path) {
            if (present(value, path) && value <= 0) issue(path, "INVALID");
        }
        void endpoint(BindingProfile.Endpoint endpoint, String path) {
            if (!present(endpoint, path)) return;
            if (text(endpoint.host(), path + ".host")) {
                String host = endpoint.host().toLowerCase(Locale.ROOT).replaceFirst("\\.$", "");
                if (host.equals("localhost") || host.endsWith(".localhost") || host.equals("0.0.0.0")
                        || host.startsWith("127.") || host.equals("::") || host.equals("::1")
                        || host.matches("(192\\.0\\.2|198\\.51\\.100|203\\.0\\.113)\\..*")
                        || host.matches("(.+\\.)?example\\.(com|org|net)") || host.endsWith(".example")
                        || host.endsWith(".invalid") || host.equals("example") || host.equals("*"))
                    issue(path + ".host", "PLACEHOLDER");
                else if (!host.matches("[a-z0-9][a-z0-9.:-]*") || host.contains(".."))
                    issue(path + ".host", "INVALID");
            }
            positive(endpoint.port(), path + ".port");
            if (endpoint.port() != null && endpoint.port() > 65535) issue(path + ".port", "INVALID");
        }
        void leg(BindingProfile.Leg leg, String path) {
            if (!present(leg, path)) return;
            text(leg.logicalPeerId(), path + ".logicalPeerId");
            present(leg.localRole(), path + ".localRole");
            endpoint(leg.localEndpoint(), path + ".localEndpoint");
            endpoint(leg.remoteEndpoint(), path + ".remoteEndpoint");
            framing(leg.framing(), path + ".framing");
            if (present(leg.timeouts(), path + ".timeouts")) {
                positive(leg.timeouts().connectMillis(), path + ".timeouts.connectMillis");
                positive(leg.timeouts().responseMillis(), path + ".timeouts.responseMillis");
                positive(leg.timeouts().echoMillis(), path + ".timeouts.echoMillis");
            }
            if (present(leg.security(), path + ".security")) {
                text(leg.security().transportRef(), path + ".security.transportRef");
                text(leg.security().messageProviderRef(), path + ".security.messageProviderRef");
                text(leg.security().approvalRef(), path + ".security.approvalRef");
            }
            text(leg.adapterRef(), path + ".adapterRef");
            text(leg.dialectRef(), path + ".dialectRef");
            text(leg.networkManagementRef(), path + ".networkManagementRef");
            text(leg.correlationRef(), path + ".correlationRef");
        }
        void framing(BindingProfile.Framing framing, String path) {
            if (!present(framing, path)) return;
            text(framing.lengthEncoding(), path + ".lengthEncoding");
            positive(framing.prefixBytes(), path + ".prefixBytes");
            present(framing.lengthIncludesPrefix(), path + ".lengthIncludesPrefix");
            present(framing.lengthIncludesHeader(), path + ".lengthIncludesHeader");
            // Chuỗi rỗng có nghĩa xác nhận không có header, khác với chưa có thông tin (null).
            if (present(framing.headerHex(), path + ".headerHex") && !framing.headerHex().matches("(?:[0-9a-fA-F]{2})*"))
                issue(path + ".headerHex", "INVALID");
            if (text(framing.charset(), path + ".charset")) {
                try { if (!Charset.isSupported(framing.charset())) issue(path + ".charset", "INVALID"); }
                catch (IllegalArgumentException ex) { issue(path + ".charset", "INVALID"); }
            }
            text(framing.bitmap(), path + ".bitmap");
            positive(framing.maxFrameBytes(), path + ".maxFrameBytes");
        }
    }
}
