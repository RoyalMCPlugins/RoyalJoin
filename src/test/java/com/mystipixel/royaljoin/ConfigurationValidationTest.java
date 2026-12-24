package com.mystipixel.royaljoin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ConfigurationValidationTest {

    @TempDir Path data;

    @Test
    void intentionalEmptyItemSetLoads() throws Exception {
        write("config.yml", "items: {}\n");
        assertEquals(0, RoyalJoinPlugin.loadCandidate(data.toFile()).defaults().size());
    }

    @Test
    void mainSyntaxErrorNamesMainFile() throws IOException {
        write("config.yml", "items: [\n");
        assertErrorContains("config.yml");
    }

    @Test
    void worldSyntaxErrorNamesWorldFile() throws IOException {
        validMain();
        write("worlds/hub.yml", "items: [\n");
        assertErrorContains("worlds/hub.yml");
    }

    @Test
    void invalidCooldownSettingRejectsWholeCandidate() throws IOException {
        write("config.yml", "cooldown:\n  spam-window-ms: 0\nitems: {}\n");
        assertErrorContains("cooldown.spam-window-ms");
    }

    @Test
    void worldModeIsTrimmedAndLimitedToExplicitModes() throws Exception {
        assertEquals("whitelist", HotbarItem.normalizeWorldMode("  WHITELIST  ", "menu"));
        assertThrows(ConfigException.class, () -> HotbarItem.normalizeWorldMode("allowlist", "menu"));
    }

    @Test
    void commandIsTrimmedAndOneOptionalSlashIsRemoved() throws Exception {
        assertEquals("menu open", HotbarItem.normalizeCommand("   /menu open   ", "menu"));
    }

    @Test
    void blankAndSlashOnlyCommandsAreRejectedWithItemCause() throws IOException {
        ConfigException error = assertThrows(ConfigException.class,
                () -> HotbarItem.normalizeCommand(" / ", "menu"));
        assertTrue(error.getMessage().contains("item 'menu': command"));
        assertThrows(ConfigException.class, () -> HotbarItem.normalizeCommand(" /// ", "menu"));
    }

    @Test
    void aFailedSecondParseCannotAlterLastGoodSnapshot() throws Exception {
        write("config.yml", "items: {}\nsettings:\n  debug: true\n");
        RoyalJoinPlugin.ActiveConfig good = RoyalJoinPlugin.loadCandidate(data.toFile());
        write("config.yml", "cooldown:\n  between-uses-ms: nope\nitems: {}\n");
        assertThrows(ConfigException.class, () -> RoyalJoinPlugin.loadCandidate(data.toFile()));
        assertTrue(good.debug());
    }

    @Test
    void aMissingCooldownMessageFallsBackToTheShippedText() throws Exception {
        validMain();
        assertEquals("&cEasy, that's on cooldown for %seconds%s.",
                RoyalJoinPlugin.loadCandidate(data.toFile()).cooldownMessage());
    }

    @Test
    void anEmptyCooldownMessageStaysSilent() throws Exception {
        write("config.yml", "items: {}\ncooldown:\n  message: \"\"\n");
        assertEquals("", RoyalJoinPlugin.loadCandidate(data.toFile()).cooldownMessage());
    }

    // J5: at startup one mistake must not take every item away (items are built without a server here,
    // so the broken ones are malformed entries, not unknown materials)
    @Test
    void startupSkipsOnlyTheBrokenItem() throws Exception {
        write("config.yml", "items:\n  broken: 5\nsettings:\n  debug: true\n");
        java.util.List<String> skipped = new java.util.ArrayList<>();
        RoyalJoinPlugin.ActiveConfig config = RoyalJoinPlugin.loadCandidate(data.toFile(), skipped);
        assertTrue(config.defaults().isEmpty());
        assertTrue(config.debug(), "the rest of config.yml still loads");
        assertEquals(1, skipped.size());
        assertTrue(skipped.get(0).contains("broken"), skipped.get(0));
        // a reload stays all-or-nothing
        assertThrows(ConfigException.class, () -> RoyalJoinPlugin.loadCandidate(data.toFile()));
    }

    @Test
    void startupSkipsAnUnreadableWorldFileAndKeepsTheRest() throws Exception {
        validMain();
        write("worlds/farm.yml", "items: [\n");
        write("worlds/hub.yml", "inherit-default: true\nitems: {}\n");
        java.util.List<String> skipped = new java.util.ArrayList<>();
        RoyalJoinPlugin.ActiveConfig config = RoyalJoinPlugin.loadCandidate(data.toFile(), skipped);
        assertTrue(config.perWorld().get("farm").isEmpty(), "no items, not config.yml's");
        assertFalse(config.inheritsDefault().get("farm"));
        assertTrue(config.perWorld().containsKey("hub"));
        assertTrue(config.inheritsDefault().get("hub"));
        assertEquals(1, skipped.size());
        assertTrue(skipped.get(0).contains("worlds/farm.yml"), skipped.get(0));
    }

    @Test
    void startupFallsBackToTheDefaultForABadSetting() throws Exception {
        write("config.yml", "cooldown:\n  spam-window-ms: 0\nitems: {}\n");
        java.util.List<String> skipped = new java.util.ArrayList<>();
        assertEquals(3000, RoyalJoinPlugin.loadCandidate(data.toFile(), skipped).spamWindowMillis());
        assertEquals(1, skipped.size());
    }

    private String item(String mode, String command) {
        return "items:\n  menu:\n    material: NETHER_STAR\n    slot: 9\n    command: \""
                + command + "\"\n    world-mode: \"" + mode + "\"\n";
    }

    private void validMain() throws IOException { write("config.yml", "items: {}\n"); }

    private void assertErrorContains(String expected) {
        ConfigException error = assertThrows(ConfigException.class,
                () -> RoyalJoinPlugin.loadCandidate(data.toFile()));
        assertTrue(error.getMessage().contains(expected), error.getMessage());
    }

    private void write(String relative, String body) throws IOException {
        Path file = data.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, body);
    }
}
