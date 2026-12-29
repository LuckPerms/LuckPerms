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

package me.lucko.luckperms.fidorial.context;

import fr.fidorial.entity.GameMode;
import fr.fidorial.entity.player.Player;
import fr.fidorial.event.EventBus;
import fr.fidorial.event.EventPriority;
import fr.fidorial.event.player.PlayerRespawnEvent;
import fr.fidorial.event.player.PlayerTeleportEvent;
import fr.fidorial.world.World;
import me.lucko.luckperms.common.config.ConfigKeys;
import me.lucko.luckperms.common.context.ImmutableContextSetImpl;
import me.lucko.luckperms.common.util.EnumNamer;
import me.lucko.luckperms.fidorial.LPFidorialPlugin;
import me.lucko.luckperms.fidorial.loader.AdventureBridge;
import net.luckperms.api.context.Context;
import net.luckperms.api.context.ContextCalculator;
import net.luckperms.api.context.ContextConsumer;
import net.luckperms.api.context.ContextSet;
import net.luckperms.api.context.DefaultContextKeys;
import net.luckperms.api.context.ImmutableContextSet;
import org.jspecify.annotations.NonNull;

import java.util.Set;

public class FidorialPlayerCalculator implements ContextCalculator<Player> {
    private static final EnumNamer<GameMode> GAMEMODE_NAMER = new EnumNamer<>(
            GameMode.class,
            EnumNamer.LOWER_CASE_NAME
    );

    private final LPFidorialPlugin plugin;

    private final boolean gamemode;
    private final boolean world;
    private final boolean dimensionType;

    public FidorialPlayerCalculator(final LPFidorialPlugin plugin, final Set<String> disabled) {
        this.plugin = plugin;
        this.gamemode = !disabled.contains(DefaultContextKeys.GAMEMODE_KEY);
        this.world = !disabled.contains(DefaultContextKeys.WORLD_KEY);
        this.dimensionType = !disabled.contains(DefaultContextKeys.DIMENSION_TYPE_KEY);
    }

    public void registerEvents(final EventBus bus) {
        bus.subscribe(PlayerTeleportEvent.class, EventPriority.MONITOR, this::onPlayerTeleport);
        bus.subscribe(PlayerRespawnEvent.class, EventPriority.MONITOR, this::onPlayerRespawn);
    }

    @Override
    public void calculate(@NonNull final Player target, @NonNull final ContextConsumer consumer) {
        if (this.gamemode) {
            consumer.accept(DefaultContextKeys.GAMEMODE_KEY, GAMEMODE_NAMER.name(target.gameMode()));
        }

        final World world = target.world();
        if (this.dimensionType) {
            consumer.accept(DefaultContextKeys.DIMENSION_TYPE_KEY, AdventureBridge.getDimensionTypeName(world));
        }

        if (this.world) {
            this.plugin.getConfiguration().get(ConfigKeys.WORLD_REWRITES).rewriteAndSubmit(AdventureBridge.getWorldName(world), consumer);
        }
    }

    @Override
    public @NonNull ContextSet estimatePotentialContexts() {
        final ImmutableContextSet.Builder builder = new ImmutableContextSetImpl.BuilderImpl();

        if (this.gamemode) {
            for (final GameMode mode : GameMode.values()) {
                builder.add(DefaultContextKeys.GAMEMODE_KEY, GAMEMODE_NAMER.name(mode));
            }
        }

        for (final World world : this.plugin.getBootstrap().getServer().worlds().all()) {
            if (this.dimensionType) {
                builder.add(DefaultContextKeys.DIMENSION_TYPE_KEY, AdventureBridge.getDimensionTypeName(world));
            }

            if (this.world) {
                final String name = AdventureBridge.getWorldName(world);
                if (Context.isValidValue(name)) {
                    builder.add(DefaultContextKeys.WORLD_KEY, name);
                }
            }
        }

        return builder.build();
    }

    private void onPlayerTeleport(final PlayerTeleportEvent e) {
        if (!e.isCancelled() && !e.from().world().equals(e.to().world())) {
            signalContextUpdateNextTick(e.player());
        }
    }

    private void onPlayerRespawn(final PlayerRespawnEvent e) {
        signalContextUpdateNextTick(e.player());
    }

    private void signalContextUpdateNextTick(final Player player) {
        player.executeDelayed(() -> this.plugin.getContextManager().signalContextUpdate(player), 1);
    }
}
