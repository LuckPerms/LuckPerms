/*
 * This file is part of LuckPerms, licensed under the MIT License.
 *
 *  Copyright (c) lucko (Luck) <luck@lucko.me>
 *  Copyright (c) contributors
 *
 *  Permission is hereby granted, free of charge, to any person obtaining a copy
 *  of this software and associated documentation files (the "Software"), to deal
 *  in the Software without restriction, including without limitation the rights
 *  to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 *  copies of the Software, and to permit persons to whom the Software is
 *  furnished to do so, subject to the following conditions:
 *
 *  The above copyright notice and this permission notice shall be included in all
 *  copies or substantial portions of the Software.
 *
 *  THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 *  IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 *  FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 *  AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 *  LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 *  OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 *  SOFTWARE.
 */

package me.lucko.luckperms.common.locale;

import me.lucko.luckperms.common.plugin.LuckPermsPlugin;
import me.lucko.luckperms.common.plugin.bootstrap.LuckPermsBootstrap;
import me.lucko.luckperms.common.plugin.logging.PluginLogger;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.util.UTF8ResourceBundleControl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class TranslationTest {

    @Test
    public void testBundleParse() {
        ResourceBundle bundle = ResourceBundle.getBundle("luckperms", Locale.ENGLISH, UTF8ResourceBundleControl.get());
        Set<String> keys = bundle.keySet();
        assertTrue(keys.size() > 100);

        for (String key : keys) {
            assertTrue(key.startsWith("luckperms."), "key " + key + " should start with 'luckperms.'");
        }
    }

    @Test
    public void testMessagesAreTranslatedDuringReload(@TempDir Path directory) throws IOException {
        LuckPermsPlugin plugin = mock(LuckPermsPlugin.class);
        LuckPermsBootstrap bootstrap = mock(LuckPermsBootstrap.class);
        PluginLogger logger = mock(PluginLogger.class);
        when(plugin.getBootstrap()).thenReturn(bootstrap);
        when(plugin.getLogger()).thenReturn(logger);
        when(bootstrap.getConfigDirectory()).thenReturn(directory);

        TranslationManager manager = new TranslationManager(plugin);
        manager.reload();
        String expected = renderExample();
        assertTrue(expected.contains(" "), expected);

        // the warning about this file is logged in the middle of the next reload
        Files.write(directory.resolve("translations").resolve("custom").resolve("de.properties"), "broken=\\u00".getBytes(StandardCharsets.UTF_8));
        List<String> duringReload = new ArrayList<>();
        doAnswer(call -> duringReload.add(renderExample())).when(logger).warn(anyString(), any());

        manager.reload();
        assertEquals(List.of(expected), duringReload);
        assertEquals(expected, renderExample());
    }

    private static String renderExample() {
        Component message = Component.translatable("luckperms.command.generic.permission.unset");
        return PlainTextComponentSerializer.plainText().serialize(TranslationManager.render(message, Locale.ENGLISH));
    }

}
