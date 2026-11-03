package vn.acq.simulator.contract;

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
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
            if (Set.of("na", "none", "null", "pending", "unresolved", "unspecified", "notapplicable",
                    "notavailable", "notspecified", "notset", "tobeconfirmed", "tobedefined", "tobedecided")
                    .contains(normalized.replaceAll("[\\s/_.-]", "")) || normalized.matches("[-?]+")
                    || normalized.matches(".*(tbd|todo|placeholder|change[-_ ]?me|unknown|unconfirmed|unset|<|>|\\$\\{).*")) {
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
                String code = hostIssue(host);
                if (code != null) issue(path + ".host", code);
            }
            positive(endpoint.port(), path + ".port");
            if (endpoint.port() != null && endpoint.port() > 65535) issue(path + ".port", "INVALID");
        }
        // Chỉ phân tích literal/nhãn DNS trong bộ nhớ, không resolve tên hoặc mở socket.
        String hostIssue(String host) {
            if (host.contains(":")) {
                byte[] address = ipv6(host);
                return address == null ? "INVALID" : reservedIpv6(address) ? "PLACEHOLDER" : null;
            }
            if (host.matches("[0-9.]+")) {
                int[] address = ipv4(host);
                return address == null ? "INVALID" : reservedIpv4(address) ? "PLACEHOLDER" : null;
            }
            if (host.equals("localhost") || host.endsWith(".localhost")
                    || host.matches("(.+\\.)?example\\.(com|org|net)") || host.endsWith(".example")
                    || host.endsWith(".invalid") || host.equals("example") || host.equals("*")) return "PLACEHOLDER";
            if (host.length() > 253) return "INVALID";
            for (String label : host.split("\\.", -1))
                if (!label.matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")) return "INVALID";
            return null;
        }
        int[] ipv4(String host) {
            String[] parts = host.split("\\.", -1);
            if (parts.length != 4) return null;
            int[] result = new int[4];
            for (int i = 0; i < 4; i++) {
                if (!parts[i].matches("0|[1-9][0-9]{0,2}")) return null;
                result[i] = Integer.parseInt(parts[i]);
                if (result[i] > 255) return null;
            }
            return result;
        }
        byte[] ipv6(String host) {
            // IPv4 nhúng chiếm hai nhóm cuối; xử lý cùng quy tắc octet trước khi ghép IPv6.
            if (host.contains(".")) {
                int lastColon = host.lastIndexOf(':');
                int[] tail = ipv4(host.substring(lastColon + 1));
                if (tail == null) return null;
                host = host.substring(0, lastColon + 1) + Integer.toHexString(tail[0] * 256 + tail[1])
                        + ":" + Integer.toHexString(tail[2] * 256 + tail[3]);
            }
            String[] halves = host.split("::", -1);
            if (halves.length > 2) return null;
            int[] left = hexGroups(halves[0]);
            int[] right = hexGroups(halves.length == 2 ? halves[1] : "");
            if (left == null || right == null) return null;
            int count = left.length + right.length;
            if (halves.length == 1 ? count != 8 : count >= 8) return null;
            byte[] result = new byte[16];
            for (int i = 0; i < left.length; i++) putGroup(result, i, left[i]);
            for (int i = 0; i < right.length; i++) putGroup(result, 8 - right.length + i, right[i]);
            return result;
        }
        int[] hexGroups(String text) {
            if (text.isEmpty()) return new int[0];
            String[] parts = text.split(":", -1);
            int[] result = new int[parts.length];
            for (int i = 0; i < parts.length; i++) {
                if (!parts[i].matches("[0-9a-f]{1,4}")) return null;
                result[i] = Integer.parseInt(parts[i], 16);
            }
            return result;
        }
        void putGroup(byte[] result, int index, int value) {
            result[index * 2] = (byte) (value >>> 8); result[index * 2 + 1] = (byte) value;
        }
        boolean reservedIpv4(int[] ip) {
            return ip[0] == 127 || ip[0] == 0 && ip[1] == 0 && ip[2] == 0 && ip[3] == 0
                    || ip[0] == 192 && ip[1] == 0 && ip[2] == 2
                    || ip[0] == 198 && ip[1] == 51 && ip[2] == 100
                    || ip[0] == 203 && ip[1] == 0 && ip[2] == 113;
        }
        boolean zeroPrefix(byte[] ip, int length) {
            for (int i = 0; i < length; i++) if (ip[i] != 0) return false;
            return true;
        }
        boolean reservedIpv6(byte[] ip) {
            if (zeroPrefix(ip, 15) && (ip[15] == 0 || ip[15] == 1)) return true;
            if (ip[0] == 0x20 && ip[1] == 1 && ip[2] == 0x0d && Byte.toUnsignedInt(ip[3]) == 0xb8) return true;
            if (zeroPrefix(ip, 12) || zeroPrefix(ip, 10) && ip[10] == -1 && ip[11] == -1)
                return reservedIpv4(new int[]{Byte.toUnsignedInt(ip[12]), Byte.toUnsignedInt(ip[13]),
                        Byte.toUnsignedInt(ip[14]), Byte.toUnsignedInt(ip[15])});
            return false;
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
