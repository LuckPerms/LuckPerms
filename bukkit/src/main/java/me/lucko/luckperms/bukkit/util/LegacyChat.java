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

package me.lucko.luckperms.bukkit.util;

import me.lucko.luckperms.common.locale.TranslationManager;
import net.kyori.adventure.platform.bukkit.BukkitComponentSerializer;
import net.kyori.adventure.text.Component;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.chat.ComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;

/**
 * Sends messages on 1.7.10 servers, where the adventure-platform library fails in two ways.
 *
 * <p>Spigot and Paper let 1.8 clients in, so their chat packet has a constructor which takes the position of
 * a message. The library mistakes it for the one added in 1.19, calls it with the wrong arguments and drops
 * the message silently.</p>
 *
 * <p>The library also needs a class for proxied senders which was added in 1.8. It is only looked up for
 * RCON, command blocks and the like, which then fail with an error.</p>
 */
public final class LegacyChat {
    private LegacyChat() {}

    private static final boolean PLAYERS_AFFECTED = arePlayersAffected();
    private static final boolean OTHERS_AFFECTED = areOthersAffected();

    private static boolean arePlayersAffected() {
        try {
            Class<?> component = Class.forName(CraftBukkitImplementation.nms("IChatBaseComponent"));
            Class.forName(CraftBukkitImplementation.nms("PacketPlayOutChat")).getConstructor(component, int.class);
            Player.Spigot.class.getMethod("sendMessage", BaseComponent[].class);
            return true;
        } catch (ReflectiveOperationException | LinkageError e) {
            return false;
        }
    }

    private static boolean areOthersAffected() {
        try {
            Class.forName("org.bukkit.command.ProxiedCommandSender");
            return false;
        } catch (ClassNotFoundException e) {
            return true;
        }
    }

    public static boolean isRequired(CommandSender sender) {
        return sender instanceof Player ? PLAYERS_AFFECTED : OTHERS_AFFECTED && !(sender instanceof ConsoleCommandSender);
    }

    public static void sendMessage(CommandSender sender, Component message) {
        if (sender instanceof Player) {
            Player player = (Player) sender;
            Component rendered = TranslationManager.render(message, PlayerLocaleUtil.getLocale(player));
            player.spigot().sendMessage(ComponentSerializer.parse(BukkitComponentSerializer.gson().serialize(rendered)));
        } else {
            sender.sendMessage(BukkitComponentSerializer.legacy().serialize(TranslationManager.render(message)));
        }
    }
}
