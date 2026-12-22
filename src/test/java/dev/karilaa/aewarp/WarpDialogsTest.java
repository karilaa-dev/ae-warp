package dev.karilaa.aewarp;

import static org.junit.jupiter.api.Assertions.*;

import dev.karilaa.aewarp.WarpDialogs.Draft;
import org.junit.jupiter.api.Test;

class WarpDialogsTest {
    @Test
    void correctingANamePreservesInputAndTheChosenVisibility() {
        var initial = new Draft("", false, null);
        var invalid = initial.edited("Дом!", "hidden", name -> false);
        assertEquals(new Draft("Дом!", true, "error.name"), invalid);
        var duplicate = invalid.edited("дом", "hidden", "Дом"::equalsIgnoreCase);
        assertEquals(new Draft("дом", true, "dialog.duplicate"), duplicate);
        var corrected = duplicate.edited(" Дом_2 ", "hidden", "Дом"::equalsIgnoreCase);
        assertEquals(new Draft("Дом_2", true, null), corrected);
        assertEquals(new Draft("Дом_2", false, null), corrected.edited("Дом_2", "profile", name -> false));
    }

    @Test
    void malformedResponsesCannotPublishOrResetPrivacy() {
        var hidden = new Draft("", true, null);
        for (String choice : new String[]{null, "", "public", "other"}) {
            assertEquals(new Draft("home", true, "dialog.selection"),
                    hidden.edited("home", choice, name -> false));
        }
        for (String name : new String[]{null, "  ", "a".repeat(33)}) {
            assertEquals(new Draft("", true, "error.name"), hidden.edited(name, "hidden", unused -> false));
        }
    }
}
