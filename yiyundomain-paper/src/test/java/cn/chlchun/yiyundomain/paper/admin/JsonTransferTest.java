package cn.chlchun.yiyundomain.paper.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonParser;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JsonTransferTest {
    @Test
    void exportedDocumentHasAnExplicitTypeAndVersion() throws IOException {
        var document = JsonParser.parseString(JsonTransfer.newDocument().toString()).getAsJsonObject();
        assertEquals("yiyundomain:v1/domains", document.get("type").getAsString());
        assertEquals(1, document.get("format").getAsInt());
        JsonTransfer.validateFormat(document);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"type\":\"yiyundomain:beta9/domains\",\"format\":1}", "{\"type\":\"yiyundomain:domains\",\"format\":1}", "{\"format\":1}", "{\"format\":4}", "{\"type\":\"other\",\"format\":1}",
            "{\"type\":\"yiyundomain:v1/domains\"}", "{\"type\":\"yiyundomain:v1/domains\",\"format\":2}",
            "{\"type\":\"yiyundomain:v1/domains\",\"format\":1.5}", "{\"type\":\"yiyundomain:v1/domains\",\"format\":\"1\"}"})
    void refusesOtherFormatsBeforeReadingRecords(String json) {
        var document = JsonParser.parseString(json).getAsJsonObject();
        assertThrows(IOException.class, () -> JsonTransfer.validateFormat(document));
    }
}
