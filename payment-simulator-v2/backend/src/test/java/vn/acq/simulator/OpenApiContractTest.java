package vn.acq.simulator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;
import static org.junit.jupiter.api.Assertions.*;

class OpenApiContractTest {
    @Test void openApiIsValidYamlWithResolvedReferencesAndUniqueOperations() throws Exception {
        Path path=Path.of(System.getProperty("basedir"),"..","docs","api","openapi.yaml").normalize();
        JsonNode document;
        try(var input=Files.newInputStream(path)) { document=new ObjectMapper().valueToTree(new Yaml().load(input)); }
        assertEquals("3.0.3",document.path("openapi").asText());
        var operations=new HashSet<String>();
        visit(document,document,operations);
        assertEquals(40,operations.size());
        for(String pathName:new String[]{"/auth/login","/auth/me","/auth/logout","/auth/csrf","/users","/merchants","/terminals","/transactions","/transactions/{id}","/submissions/{key}"})
            assertTrue(document.path("paths").has(pathName));
    }
    private void visit(JsonNode node,JsonNode root,Set<String> operations) {
        if(node.isObject()) {
            if(node.has("$ref")) {
                String ref=node.path("$ref").asText();assertTrue(ref.startsWith("#/"));
                assertFalse(root.at(ref.substring(1)).isMissingNode(),"Missing reference: "+ref);
            }
            if(node.has("operationId")) assertTrue(operations.add(node.path("operationId").asText()));
        }
        if(node.isContainerNode()) node.forEach(child -> visit(child,root,operations));
    }
}
