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

package me.lucko.luckperms.fidorial.loader;

import com.google.gson.JsonElement;
import fr.fidorial.command.CommandSender;
import fr.fidorial.entity.player.Player;
import fr.fidorial.event.connection.ConnectionLoginAttemptEvent;
import fr.fidorial.plugin.PluginContext;
import fr.fidorial.world.World;
import net.kyori.adventure.identity.Identity;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.util.Locale;

public final class AdventureBridge {
    private AdventureBridge() {}

    public static void sendMessage(final CommandSender sender, final JsonElement message) {
        sender.sendMessage(deserialize(message));
    }

    public static void refuseLogin(final ConnectionLoginAttemptEvent event, final JsonElement reason) {
        event.refuse(deserialize(reason));
    }

    public static void kick(final Player player, final JsonElement reason) {
        player.kick(deserialize(reason));
    }

    public static @Nullable Locale getLocale(final CommandSender sender) {
        return sender.get(Identity.LOCALE).orElse(null);
    }

    public static String getWorldName(final World world) {
        return world.key().asMinimalString();
    }

    public static String getDimensionTypeName(final World world) {
        return world.dimensionType().key().key().asMinimalString();
    }

    public static Logger getLogger(final PluginContext context) {
        return context.logger();
    }

    private static Component deserialize(final JsonElement json) {
        return GsonComponentSerializer.gson().deserializeFromTree(json);
    }
}
