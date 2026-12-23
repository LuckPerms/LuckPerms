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

package me.lucko.luckperms.hytale.service;

import com.google.common.collect.ImmutableSet;
import com.hypixel.hytale.server.core.permissions.provider.HytalePermissionsProvider;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A thread-safe map of player UUIDs to their virtual groups.
 */
public class PlayerVirtualGroupsMap {

    /** The default set of groups a player has, if not otherwise defined */
    private static final ImmutableSet<String> DEFAULT_GROUPS = ImmutableSet.copyOf(HytalePermissionsProvider.DEFAULT_GROUP_LIST);

    private final Map<UUID, ImmutableSet<String>> uuidToGroups = new ConcurrentHashMap<>();

    public void addPlayerToGroup(UUID uuid, String group) {
        this.uuidToGroups.compute(uuid, (key, existing)-> {
            if (existing == null) {
                return ImmutableSet.of(group);
            } else {
                if (existing.contains(group)) {
                    return existing;
                } else {
                    ImmutableSet.Builder<String> builder = ImmutableSet.builder();
                    builder.addAll(existing);
                    builder.add(group);
                    return builder.build();
                }
            }
        });
    }

    public boolean removePlayerFromGroup(UUID uuid, String group) {
        AtomicBoolean removed = new AtomicBoolean();
        this.uuidToGroups.computeIfPresent(uuid, (key, existing) -> {
            if (!existing.contains(group)) {
                removed.set(false);
                return existing;
            } else {
                removed.set(true);
                if (existing.size() == 1) {
                    return null;
                }

                ImmutableSet.Builder<String> builder = ImmutableSet.builder();
                for (String g : existing) {
                    if (!g.equals(group)) {
                        builder.add(g);
                    }
                }
                return builder.build();
            }
        });
        return removed.get();
    }

    public Set<UUID> removeAllPlayersFromGroup(String group) {
        Set<UUID> removed = new HashSet<>();
        for (UUID uuid : this.uuidToGroups.keySet()) {
            if (removePlayerFromGroup(uuid, group)) {
                removed.add(uuid);
            }
        }
        return removed;
    }

    public Set<UUID> getAllPlayersInGroup(String group) {
        Set<UUID> players = new HashSet<>();
        this.uuidToGroups.forEach((uuid, groups) -> {
            if (groups.contains(group)) {
                players.add(uuid);
            }
        });
        return players;
    }

    public void addPlayerToGroupAndRemoveAllOthers(UUID uuid, String group) {
        this.uuidToGroups.compute(uuid, (key, existing)-> {
            if (existing != null && existing.size() == 1 && existing.contains(group)) {
                return existing;
            } else {
                return ImmutableSet.of(group);
            }
        });
    }

    public ImmutableSet<String> getPlayerGroups(UUID uuid) {
        return this.uuidToGroups.getOrDefault(uuid, DEFAULT_GROUPS);
    }

}
