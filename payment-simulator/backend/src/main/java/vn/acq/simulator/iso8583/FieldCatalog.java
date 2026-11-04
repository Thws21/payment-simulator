package vn.acq.simulator.iso8583;

import java.io.InputStream;
import java.util.*;
import java.util.regex.Pattern;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

// Danh mục nguồn độc lập với profile lab cũ; DE1 là bitmap điều khiển, không phải payload.
public final class FieldCatalog {
    public static final String DEMONSTRATION_DIALECT = "DEMONSTRATION_ASCII_HEX_BITMAP_V1";
    public enum Direction { MEMBER_TO_SW, SW_TO_MEMBER, ACQ_TO_SW, SW_TO_ISS, ISS_TO_SW, SW_TO_ACQ }
    public record Element(int number, String format, List<String> rules, String notes) {
        public Element { rules = List.copyOf(rules); }
        public String rule(Profile profile, Direction direction) {
            int index = profile.directions().indexOf(direction);
            if (index < 0) throw new CodecException("UNSUPPORTED_DIRECTION", number, 0);
            return rules.get(index);
        }
        public String inheritedRule(Profile profile, Direction direction) {
            int index=profile.directions().indexOf(direction);
            if(index<0)throw new CodecException("UNSUPPORTED_DIRECTION",number,0);
            while(index>=0&&rules.get(index).equals("→"))index--;
            if(index<0)throw new CodecException("PRESENCE_RULE_UNRESOLVED",number,0);
            return rules.get(index);
        }
    }
    public record Profile(String id, String source, String sourceDocument, String status,
            String demonstrationDialect, String secondaryBitmapPolicy, List<Direction> directions,
            String mtiFormat, List<String> mtis, String mtiNotes, Element primaryBitmap,
            SortedMap<Integer, Element> fields, List<String> issues) {
        public Profile {
            directions = List.copyOf(directions); mtis = List.copyOf(mtis);
            fields = Collections.unmodifiableSortedMap(new TreeMap<>(fields)); issues = List.copyOf(issues);
        }
        public String mti(Direction direction) {
            if (!directions.contains(direction)) throw new CodecException("UNSUPPORTED_DIRECTION", 0, 0);
            return mtis.get(switch (direction) { case SW_TO_MEMBER, ISS_TO_SW, SW_TO_ACQ -> 1; default -> 0; });
        }
        public Map<Integer, FieldDefinitions.Field> wireDefinitions() {
            Map<Integer, FieldDefinitions.Field> result = new TreeMap<>();
            fields.values().stream().filter(f -> f.number() != 1).forEach(f -> result.put(f.number(), definition(f)));
            return Collections.unmodifiableMap(result);
        }
    }
    private static final List<String> IDS = List.of("network-management", "key-exchange", "retail-pos",
            "cash-atm", "balance-atm", "balance-pos", "mini-atm", "reversal-atm", "reversal-pos");
    private static final Map<String, Profile> PROFILES = load();
    public static Map<String, Profile> profiles() { return PROFILES; }
    public static Profile profile(String id) {
        Profile profile = PROFILES.get(id);
        if (profile == null) throw new CodecException("UNSUPPORTED_PROFILE", 0, 0);
        return profile;
    }
    private static Map<String, Profile> load() {
        Map<String, Profile> result = new LinkedHashMap<>();
        LoaderOptions options = new LoaderOptions(); options.setAllowDuplicateKeys(false);
        var yaml = new Yaml(new SafeConstructor(options));
        for (String id : IDS) {
            try (InputStream input = FieldCatalog.class.getResourceAsStream("/contract/profiles/" + id + ".yaml")) {
                if (input == null) throw new IllegalStateException("PROFILE_RESOURCE_MISSING");
                Map<String, Object> root = map(yaml.load(input));
                List<Direction> directions = strings(root.get("directions")).stream().map(Direction::valueOf).toList();
                Map<String, Object> mti = map(root.get("mti"));
                SortedMap<Integer, Element> fields = new TreeMap<>(); int previous = 0;
                for (Object row : (List<?>) root.get("fields")) {
                    Map<String, Object> f = map(row); int number = ((Number) f.get("number")).intValue();
                    if (number <= previous || number > 128) throw new IllegalStateException("PROFILE_FIELD_ORDER");
                    Element element = element(number, f, directions.size());
                    if (number == 1 && !element.format().equals("an16")) throw new IllegalStateException("PROFILE_BITMAP_FORMAT");
                    if (number != 1) definition(element);
                    fields.put(number, element); previous = number;
                }
                var profile = new Profile(text(root, "id"), text(root, "source"), text(root, "sourceDocument"),
                        text(root, "status"), text(root, "demonstrationDialect"), text(root, "secondaryBitmapPolicy"),
                        directions, text(mti, "format"), strings(mti.get("values")), text(mti, "notes"),
                        element(0, map(root.get("primaryBitmap")), directions.size()), fields, strings(root.get("issues")));
                if (!id.equals(profile.id()) || !profile.mtiFormat().equals("n4") || profile.mtis().size() != 2
                        || profile.mtis().stream().anyMatch(v -> !v.matches("[0-9]{4}")) || !fields.containsKey(1)
                        || !profile.primaryBitmap().format().equals("an16")) throw new IllegalStateException("PROFILE_HEADER");
                result.put(id, profile);
            } catch (Exception e) { throw new IllegalStateException("INVALID_SOURCE_PROFILE:" + id, e); }
        }
        return Collections.unmodifiableMap(result);
    }
    private static Element element(int number, Map<String, Object> data, int columns) {
        var element = new Element(number, text(data, "format"), strings(data.get("rules")), text(data, "notes"));
        if (element.rules().size() != columns || element.rules().stream().anyMatch(r ->
                !Set.of("M", "C", "O", "ME", "CE", "OE", "→", "C+", "M+", "O+", "+", "-").contains(r)))
            throw new IllegalStateException("PROFILE_RULES");
        return element;
    }
    private static FieldDefinitions.Field definition(Element element) {
        var matcher = Pattern.compile("(ans|an|n|z|b)(\\.\\.)?([0-9]+)(?: (LLVAR|LLLVAR))?").matcher(element.format());
        if (!matcher.matches()) throw new IllegalStateException("PROFILE_FORMAT");
        int prefix = matcher.group(4) == null ? 0 : matcher.group(4).equals("LLVAR") ? 2 : 3;
        int max = Integer.parseInt(matcher.group(3));
        if ((matcher.group(2) != null) != (prefix != 0) || max < 1 || (prefix > 0 && max >= Math.pow(10, prefix)))
            throw new IllegalStateException("PROFILE_LENGTH");
        FieldDefinitions.Kind kind = switch (matcher.group(1)) {
            case "n" -> FieldDefinitions.Kind.N; case "an" -> FieldDefinitions.Kind.AN;
            case "ans" -> FieldDefinitions.Kind.ANS; case "z" -> FieldDefinitions.Kind.TRACK;
            default -> FieldDefinitions.Kind.BINARY;
        };
        var general = FieldDefinitions.ALL.get(element.number());
        if (general == null) throw new IllegalStateException("PROFILE_UNSUPPORTED_FIELD");
        return new FieldDefinitions.Field(element.number(), kind, max, prefix, general.page(), general.sensitive());
    }
    @SuppressWarnings("unchecked") private static Map<String, Object> map(Object value) { return (Map<String, Object>) value; }
    private static String text(Map<String, Object> data, String key) { return Objects.requireNonNull((String) data.get(key)); }
    private static List<String> strings(Object value) { return ((List<?>) value).stream().map(String.class::cast).toList(); }
    private FieldCatalog() {}
}
