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
import me.lucko.luckperms.common.plugin.bootstrap.LuckPermsBootstrap;
import me.lucko.luckperms.common.plugin.scheduler.SchedulerAdapter;
import me.lucko.luckperms.common.plugin.scheduler.SchedulerTask;
import net.luckperms.api.messenger.IncomingMessageConsumer;
import org.junit.jupiter.api.Test;
import redis.clients.jedis.JedisClientConfig;
import redis.clients.jedis.Protocol;
import redis.clients.jedis.UnifiedJedis;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class RedisMessengerTest {

    @Test
    public void testJedisConfigBlockingSocketTimeout() {
        JedisClientConfig disabled = RedisMessenger.jedisConfig(null, null, false, 0);
        assertEquals(0, disabled.getBlockingSocketTimeoutMillis());

        JedisClientConfig enabled = RedisMessenger.jedisConfig(null, null, false, 60_000);
        assertEquals(60_000 + Protocol.DEFAULT_TIMEOUT, enabled.getBlockingSocketTimeoutMillis());

        JedisClientConfig clamped = RedisMessenger.jedisConfig(null, null, false, Integer.MAX_VALUE);
        assertEquals(Integer.MAX_VALUE, clamped.getBlockingSocketTimeoutMillis());
    }

    @Test
    public void testKeepaliveDisabledDoesNotScheduleTask() {
        LuckPermsPlugin plugin = mock(LuckPermsPlugin.class);
        LuckPermsBootstrap bootstrap = mock(LuckPermsBootstrap.class);
        SchedulerAdapter scheduler = mock(SchedulerAdapter.class);
        when(plugin.getBootstrap()).thenReturn(bootstrap);
        when(bootstrap.getScheduler()).thenReturn(scheduler);

        RedisMessenger messenger = new RedisMessenger(plugin, mock(IncomingMessageConsumer.class));
        messenger.init(mock(UnifiedJedis.class), 0);

        verify(scheduler).executeAsync(any());
        verify(scheduler, never()).asyncRepeating(any(), eq(0L), any());
    }

    @Test
    public void testKeepaliveEnabledSchedulesAndCancelsOnClose() {
        LuckPermsPlugin plugin = mock(LuckPermsPlugin.class);
        LuckPermsBootstrap bootstrap = mock(LuckPermsBootstrap.class);
        SchedulerAdapter scheduler = mock(SchedulerAdapter.class);
        SchedulerTask task = mock(SchedulerTask.class);
        when(plugin.getBootstrap()).thenReturn(bootstrap);
        when(bootstrap.getScheduler()).thenReturn(scheduler);
        when(scheduler.asyncRepeating(any(), eq(60_000L), eq(TimeUnit.MILLISECONDS))).thenReturn(task);

        UnifiedJedis jedis = mock(UnifiedJedis.class);
        RedisMessenger messenger = new RedisMessenger(plugin, mock(IncomingMessageConsumer.class));
        messenger.init(jedis, 60_000);

        verify(scheduler).asyncRepeating(any(), eq(60_000L), eq(TimeUnit.MILLISECONDS));

        messenger.close();

        verify(task).cancel();
        verify(jedis).close();
    }
}
