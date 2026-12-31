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

package me.lucko.luckperms.fidorial;

import fr.fidorial.command.CommandSender;
import fr.fidorial.command.ConsoleCommandSender;
import fr.fidorial.entity.player.Player;
import fr.fidorial.permission.PermissionNode;
import me.lucko.luckperms.common.locale.TranslationManager;
import me.lucko.luckperms.common.sender.Sender;
import me.lucko.luckperms.common.sender.SenderFactory;
import me.lucko.luckperms.fidorial.loader.AdventureBridge;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.util.TriState;
import net.luckperms.api.util.Tristate;

import java.util.UUID;

public class FidorialSenderFactory extends SenderFactory<LPFidorialPlugin, CommandSender> {

    public FidorialSenderFactory(final LPFidorialPlugin plugin) {
        super(plugin);
    }

    @Override
    protected String getName(final CommandSender sender) {
        if (sender instanceof Player) {
            return sender.name();
        }
        return Sender.CONSOLE_NAME;
    }

    @Override
    protected UUID getUniqueId(final CommandSender sender) {
        if (sender instanceof final Player player) {
            return player.uuid();
        }
        return Sender.CONSOLE_UUID;
    }

    @Override
    protected void sendMessage(final CommandSender sender, final Component message) {
        final Component rendered = TranslationManager.render(message, AdventureBridge.getLocale(sender));
        AdventureBridge.sendMessage(sender, GsonComponentSerializer.gson().serializeToTree(rendered));
    }

    @Override
    protected Tristate getPermissionValue(final CommandSender sender, final String node) {
        final PermissionNode permission;
        try {
            permission = PermissionNode.of(node);
        } catch (final IllegalArgumentException e) {
            // Fidorial is stricter than LuckPerms about the characters allowed in a permission
            return sender instanceof final Player player
                    ? getPlugin().getPermissionResolver().checkPermission(player, node).result()
                    : Tristate.UNDEFINED;
        }
        return toTristate(sender.permissionState(permission));
    }

    @Override
    protected boolean hasPermission(final CommandSender sender, final String node) {
        return getPermissionValue(sender, node).asBoolean();
    }

    @Override
    protected void performCommand(final CommandSender sender, final String command) {
        sender.server().commands().dispatchAsync(sender.commandSource(), command).join();
    }

    @Override
    protected boolean isConsole(final CommandSender sender) {
        return sender instanceof ConsoleCommandSender;
    }

    public static Tristate toTristate(final TriState state) {
        return switch (state) {
            case TRUE -> Tristate.TRUE;
            case FALSE -> Tristate.FALSE;
            case NOT_SET -> Tristate.UNDEFINED;
        };
    }
}
