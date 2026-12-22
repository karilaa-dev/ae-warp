package dev.karilaa.aewarp;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Properties;
import org.junit.jupiter.api.Test;

class LangTest {
    private static Properties read(String language) throws IOException {
        Properties values = new Properties();
        try (var input = Lang.class.getResourceAsStream("/lang/" + language + ".properties")) {
            assertNotNull(input);
            values.load(new InputStreamReader(input, StandardCharsets.UTF_8));
        }
        return values;
    }

    @Test
    void inGameCopyHasNoMapReferencesOrDotSeparators() throws IOException {
        for (String language : new String[]{"ru", "en"}) {
            Properties strings = read(language);
            for (String key : strings.stringPropertyNames()) {
                String value = strings.getProperty(key).toLowerCase(Locale.ROOT);
                assertFalse(value.contains("bluemap"), key);
                assertFalse(value.matches(".*[.\\u00b7\\u2022\\u2219\\u22c5\\u2026].*"), key);
                if (!key.startsWith("map.")) {
                    assertFalse(value.contains("map") || value.contains("карт"), key);
                }
            }
        }
    }

    @Test
    void bothLanguagesHaveTheSameKeysAndPlaceholders() throws Exception {
        Properties english = read("en");
        Properties russian = read("ru");
        assertEquals(english.keySet(), russian.keySet());
        for (String key : english.stringPropertyNames()) {
            assertFalse(english.getProperty(key).isBlank(), key);
            assertFalse(russian.getProperty(key).isBlank(), key);
            int args = english.getProperty(key).split("%s", -1).length - 1;
            assertEquals(args, russian.getProperty(key).split("%s", -1).length - 1, key);
            Object[] values = new Object[args];
            Arrays.fill(values, "test");
            assertFalse(Lang.EN.tr(key, values).contains("%s"), key);
            assertFalse(Lang.RU.tr(key, values).contains("%s"), key);
        }
        for (Lang lang : Lang.values()) {
            for (Visibility visibility : Visibility.values()) {
                assertFalse(lang.tr(visibility.key).isBlank());
                assertFalse(lang.tr(visibility.key + ".hint").isBlank());
                assertFalse(lang.tr(visibility.key + ".action").isBlank());
            }
        }
    }
}
