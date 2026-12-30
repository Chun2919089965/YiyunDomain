package cn.chlchun.yiyundomain.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class CredentialTest {
    @Test void readsOnlyDesignatedVariablesAndNeverEchoesCredentials() {
        assertEquals(" value ", Credential.resolve("", "YD_DB", name -> name.equals("YD_DB") ? " value " : null));
        assertEquals("literal", Credential.resolve("literal", "", _ -> null));
        assertThrows(IllegalArgumentException.class, () -> Credential.resolve("", "MISSING", _ -> null));
        assertThrows(IllegalArgumentException.class, () -> Credential.resolve("", "BAD-NAME", _ -> "secret"));
        var error = assertThrows(IllegalArgumentException.class, () -> Credential.resolve("never-show", "YD_DB", _ -> "secret"));
        assertFalse(error.getMessage().contains("never-show"));
    }
}
