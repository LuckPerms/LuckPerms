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

import fr.fidorial.Server;
import fr.fidorial.entity.player.OfflinePlayer;
import fr.fidorial.entity.player.Player;
import me.lucko.luckperms.common.loader.LoaderBootstrap;
import me.lucko.luckperms.common.plugin.bootstrap.BootstrappedWithLoader;
import me.lucko.luckperms.common.plugin.bootstrap.LuckPermsBootstrap;
import me.lucko.luckperms.common.plugin.classpath.ClassPathAppender;
import me.lucko.luckperms.common.plugin.classpath.JarInJarClassPathAppender;
import me.lucko.luckperms.common.plugin.logging.PluginLogger;
import me.lucko.luckperms.common.plugin.logging.Slf4jPluginLogger;
import me.lucko.luckperms.common.plugin.scheduler.JavaSchedulerAdapter;
import me.lucko.luckperms.common.plugin.scheduler.SchedulerAdapter;
import me.lucko.luckperms.fidorial.loader.AdventureBridge;
import me.lucko.luckperms.fidorial.loader.FidorialLoaderPlugin;
import net.luckperms.api.platform.Platform;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;

/**
 * Bootstrap plugin for LuckPerms running on Fidorial.
 */
public class LPFidorialBootstrap implements LuckPermsBootstrap, LoaderBootstrap, BootstrappedWithLoader {
    /**
     * The prefix of the names Fidorial gives to plugin classloaders, followed by the plugin id
     */
    private static final String PLUGIN_CLASS_LOADER_PREFIX = "fidorial-plugin:";

    private final FidorialLoaderPlugin loader;

    /**
     * The plugin logger
     */
    private final PluginLogger logger;

    /**
     * A scheduler adapter for the platform
     */
    private final SchedulerAdapter schedulerAdapter;

    /**
     * The plugin class path appender
     */
    private final JarInJarClassPathAppender classPathAppender;

    /**
     * The plugin instance
     */
    private final LPFidorialPlugin plugin;

    /**
     * The time when the plugin was enabled
     */
    private Instant startTime;

    private final CountDownLatch loadLatch = new CountDownLatch(1);
    private final CountDownLatch enableLatch = new CountDownLatch(1);

    public LPFidorialBootstrap(final FidorialLoaderPlugin loader) {
        this.loader = loader;

        this.logger = new Slf4jPluginLogger(AdventureBridge.getLogger(loader.getContext()));
        this.schedulerAdapter = new JavaSchedulerAdapter(this);
        this.classPathAppender = new JarInJarClassPathAppender(getClass().getClassLoader());
        this.plugin = new LPFidorialPlugin(this);
    }

    @Override
    public FidorialLoaderPlugin getLoader() {
        return this.loader;
    }

    public Server getServer() {
        return this.loader.getContext().server();
    }

    @Override
    public PluginLogger getPluginLogger() {
        return this.logger;
    }

    @Override
    public SchedulerAdapter getScheduler() {
        return this.schedulerAdapter;
    }

    @Override
    public ClassPathAppender getClassPathAppender() {
        return this.classPathAppender;
    }

    @Override
    public InputStream getResourceStream(final String path) {
        // only look in our own jar, the parent classloader also sees the resources of the server
        final URL url = this.classPathAppender.getClassLoader().findResource(path);
        try {
            return url != null ? url.openStream() : null;
        } catch (final IOException e) {
            return null;
        }
    }

    @Override
    public void onLoad() {
        try {
            this.plugin.load();
        } finally {
            this.loadLatch.countDown();
        }
    }

    @Override
    public void onEnable() {
        this.startTime = Instant.now();
        try {
            this.plugin.enable();
        } finally {
            this.enableLatch.countDown();
        }
    }

    @Override
    public void onDisable() {
        // Fidorial also disables the plugins which failed to load
        if (this.startTime != null) {
            this.plugin.disable();
        }
    }

    @Override
    public CountDownLatch getEnableLatch() {
        return this.enableLatch;
    }

    @Override
    public CountDownLatch getLoadLatch() {
        return this.loadLatch;
    }

    @Override
    public String getVersion() {
        return this.loader.getContext().meta().version();
    }

    @Override
    public Instant getStartupTime() {
        return this.startTime;
    }

    @Override
    public Platform.Type getType() {
        return Platform.Type.FIDORIAL;
    }

    @Override
    public String getServerBrand() {
        return getServer().brandName();
    }

    @Override
    public String getServerVersion() {
        return getServer().buildSpecification().version();
    }

    @Override
    public Path getDataDirectory() {
        return this.loader.getContext().dataFolder().toAbsolutePath();
    }

    @Override
    public Optional<? extends Player> getPlayer(final UUID uniqueId) {
        return getServer().players().get(uniqueId);
    }

    @Override
    public Optional<UUID> lookupUniqueId(final String username) {
        return getServer().players().offline().lookup(username).join().map(OfflinePlayer::uuid);
    }

    @Override
    public Optional<String> lookupUsername(final UUID uniqueId) {
        return getServer().players().offline().refresh(uniqueId).join().name();
    }

    @Override
    public int getPlayerCount() {
        return getServer().players().count();
    }

    @Override
    public Collection<String> getPlayerList() {
        final Collection<? extends Player> players = getServer().players().online();
        final List<String> list = new ArrayList<>(players.size());
        for (final Player player : players) {
            list.add(player.name());
        }
        return list;
    }

    @Override
    public Collection<UUID> getOnlinePlayers() {
        final Collection<? extends Player> players = getServer().players().online();
        final List<UUID> list = new ArrayList<>(players.size());
        for (final Player player : players) {
            list.add(player.uuid());
        }
        return list;
    }

    @Override
    public boolean isPlayerOnline(final UUID uniqueId) {
        return getPlayer(uniqueId).isPresent();
    }

    @Override
    public @Nullable String identifyClassLoader(final ClassLoader classLoader) {
        final String name = classLoader.getName();
        if (name != null && name.startsWith(PLUGIN_CLASS_LOADER_PREFIX)) {
            return name.substring(PLUGIN_CLASS_LOADER_PREFIX.length());
        }
        return null;
    }
}
