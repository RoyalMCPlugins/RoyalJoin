package com.mystipixel.royaljoin.util;

import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TextTest {

    @Test
    void hexColoursAreReadNotPrinted() {
        var component = Text.item("&#ff8800Menu");
        assertEquals("Menu", PlainTextComponentSerializer.plainText().serialize(component));
        assertEquals(TextColor.color(0xff8800), component.children().isEmpty()
                ? component.color() : component.children().get(0).color());
    }

    @Test
    void legacyCodesStillWork() {
        assertEquals("Menu", PlainTextComponentSerializer.plainText().serialize(Text.item("&6&lMenu")));
    }
}
