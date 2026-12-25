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

package me.lucko.luckperms.common.messaging.redis;

import me.lucko.luckperms.common.plugin.LuckPermsPlugin;
import me.lucko.luckperms.common.plugin.scheduler.SchedulerTask;
import net.luckperms.api.messenger.IncomingMessageConsumer;
import net.luckperms.api.messenger.Messenger;
import net.luckperms.api.messenger.message.OutgoingMessage;
import org.jspecify.annotations.NonNull;
import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.JedisClientConfig;
import redis.clients.jedis.JedisCluster;
import redis.clients.jedis.JedisPooled;
import redis.clients.jedis.JedisPubSub;
import redis.clients.jedis.JedisSentineled;
import redis.clients.jedis.Protocol;
import redis.clients.jedis.UnifiedJedis;

import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * An implementation of {@link Messenger} using Redis.
 */
public class RedisMessenger implements Messenger {
    private static final String CHANNEL = "luckperms:update";
    private static final int SENTINEL_DEFAULT_PORT = 26379;

    private final LuckPermsPlugin plugin;
    private final IncomingMessageConsumer consumer;

    private /* final */ UnifiedJedis jedis;
    private /* final */ Subscription sub;
    private SchedulerTask keepaliveTask;
    private volatile boolean closing = false;

    public RedisMessenger(LuckPermsPlugin plugin, IncomingMessageConsumer consumer) {
        this.plugin = plugin;
        this.consumer = consumer;
    }

    public void init(List<String> addresses, String username, String password, boolean ssl) {
        this.init(addresses, username, password, ssl, 0);
    }

    public void init(List<String> addresses, String username, String password, boolean ssl, int keepaliveInterval) {
        Set<HostAndPort> hosts = addresses.stream().map(RedisMessenger::parseAddress).collect(Collectors.toSet());
        this.init(new JedisCluster(hosts, jedisConfig(username, password, ssl, keepaliveInterval)), keepaliveInterval);
    }

    public void init(String address, String username, String password, boolean ssl) {
        this.init(address, username, password, ssl, 0);
    }

    public void init(String address, String username, String password, boolean ssl, int keepaliveInterval) {
        this.init(new JedisPooled(parseAddress(address), jedisConfig(username, password, ssl, keepaliveInterval)), keepaliveInterval);
    }

    public void init(String masterName, List<String> sentinelAddresses, String username, String password, boolean ssl, String sentinelUsername, String sentinelPassword) {
        this.init(masterName, sentinelAddresses, username, password, ssl, sentinelUsername, sentinelPassword, 0);
    }

    public void init(String masterName, List<String> sentinelAddresses, String username, String password, boolean ssl, String sentinelUsername, String sentinelPassword, int keepaliveInterval) {
        Set<HostAndPort> sentinels = sentinelAddresses.stream()
                .map(addr -> parseAddress(addr, SENTINEL_DEFAULT_PORT))
                .collect(Collectors.toSet());
        this.init(new JedisSentineled(masterName, jedisConfig(username, password, ssl, keepaliveInterval), sentinels, jedisConfig(sentinelUsername, sentinelPassword, ssl, 0)), keepaliveInterval);
    }

    void init(UnifiedJedis jedis, int keepaliveInterval) {
        this.jedis = jedis;
        this.sub = new Subscription(this);
        this.plugin.getBootstrap().getScheduler().executeAsync(this.sub);
        if (keepaliveInterval > 0) {
            this.keepaliveTask = this.plugin.getBootstrap().getScheduler().asyncRepeating(
                    this.sub::sendPing,
                    keepaliveInterval,
                    TimeUnit.MILLISECONDS
            );
        }
    }

    static JedisClientConfig jedisConfig(String username, String password, boolean ssl, int keepaliveInterval) {
        DefaultJedisClientConfig.Builder builder = DefaultJedisClientConfig.builder()
                .user(username)
                .password(password)
                .ssl(ssl)
                .timeoutMillis(Protocol.DEFAULT_TIMEOUT);
        if (keepaliveInterval > 0) {
            long blockingTimeout = (long) keepaliveInterval + Protocol.DEFAULT_TIMEOUT;
            builder.blockingSocketTimeoutMillis((int) Math.min(blockingTimeout, Integer.MAX_VALUE));
        }
        return builder.build();
    }

    private static HostAndPort parseAddress(String address) {
        return parseAddress(address, Protocol.DEFAULT_PORT);
    }

    private static HostAndPort parseAddress(String address, int defaultPort) {
        me.lucko.luckperms.common.util.HostAndPort hostAndPort = new me.lucko.luckperms.common.util.HostAndPort(address)
                .requireBracketsForIPv6()
                .withDefaultPort(defaultPort);
        String host = hostAndPort.getHost();
        int port = hostAndPort.getPort();
        return new HostAndPort(host, port);
    }

    @Override
    public void sendOutgoingMessage(@NonNull OutgoingMessage outgoingMessage) {
        this.jedis.publish(CHANNEL, outgoingMessage.asEncodedString());
    }

    @Override
    public void close() {
        this.closing = true;
        if (this.keepaliveTask != null) {
            this.keepaliveTask.cancel();
        }
        if (this.sub.isSubscribed()) {
            this.sub.unsubscribe();
        }
        this.jedis.close();
    }

    private static class Subscription extends JedisPubSub implements Runnable {
        private final RedisMessenger messenger;

        private Subscription(RedisMessenger messenger) {
            this.messenger = messenger;
        }

        @Override
        public void run() {
            boolean first = true;
            while (!this.messenger.closing && !Thread.interrupted() && this.isRedisAlive()) {
                try {
                    if (first) {
                        first = false;
                    } else {
                        this.messenger.plugin.getLogger().info("Redis pubsub connection re-established");
                    }

                    this.messenger.jedis.subscribe(this, CHANNEL); // blocking call
                } catch (Exception e) {
                    if (this.messenger.closing) {
                        return;
                    }

                    this.messenger.plugin.getLogger().warn("Redis pubsub connection dropped, trying to re-open the connection", e);
                    try {
                        unsubscribe();
                    } catch (Exception ignored) {

                    }

                    // Sleep for 5 seconds to prevent massive spam in console
                    try {
                        Thread.sleep(5000);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                    }
                }
            }
        }

        @Override
        public void onMessage(String channel, String msg) {
            if (!channel.equals(CHANNEL)) {
                return;
            }
            this.messenger.consumer.consumeIncomingMessageAsString(msg);
        }

        void sendPing() {
            if (this.messenger.closing || !isSubscribed()) {
                return;
            }
            try {
                ping();
            } catch (Exception e) {
                if (!this.messenger.closing) {
                    this.messenger.plugin.getLogger().warn("Failed to send Redis pubsub keepalive ping", e);
                }
            }
        }

        private boolean isRedisAlive() {
            UnifiedJedis jedis = this.messenger.jedis;

            if (jedis instanceof JedisPooled) {
                return !((JedisPooled) jedis).getPool().isClosed();
            } else if (jedis instanceof JedisCluster) {
                return !((JedisCluster) jedis).getClusterNodes().isEmpty();
            } else if (jedis instanceof JedisSentineled) {
                return true;
            } else {
                throw new RuntimeException("Unknown jedis type: " + jedis.getClass().getName());
            }
        }
    }
}
