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

package me.lucko.luckperms.common.model.nodemap;

import me.lucko.luckperms.common.config.ConfigKeys;
import me.lucko.luckperms.common.context.comparator.ContextSetComparator;
import me.lucko.luckperms.common.model.InheritanceOrigin;
import me.lucko.luckperms.common.model.PermissionHolder;
import me.lucko.luckperms.common.node.comparator.NodeComparator;
import me.lucko.luckperms.common.util.Difference;
import me.lucko.luckperms.common.util.Difference.ChangeType;
import net.luckperms.api.context.ContextSatisfyMode;
import net.luckperms.api.context.ContextSet;
import net.luckperms.api.context.ImmutableContextSet;
import net.luckperms.api.model.data.DataType;
import net.luckperms.api.node.Node;
import net.luckperms.api.node.NodeEqualityPredicate;
import net.luckperms.api.node.metadata.NodeMetadataKey;
import net.luckperms.api.node.metadata.types.InheritanceOriginMetadata;
import net.luckperms.api.node.types.InheritanceNode;
import org.jspecify.annotations.Nullable;

import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

public class NodeMapMutable extends NodeMapBase {

    // Used in calls to Map#computeIfAbsent to make them behave like a LoadingMap/Cache
    // The key (ImmutableContextSet) isn't actually used - these are more like suppliers than functions
    private static final Function<ImmutableContextSet, SortedSet<Node>> VALUE_SET_SUPPLIER = k -> new ConcurrentSkipListSet<>(NodeComparator.descending());
    private static final Function<ImmutableContextSet, SortedSet<InheritanceNode>> INHERITANCE_VALUE_SET_SUPPLIER = k -> new ConcurrentSkipListSet<>(NodeComparator.descending());

    // Creates the Map instances used by this.map and this.inheritanceMap
    private static <N extends Node> SortedMap<ImmutableContextSet, SortedSet<N>> createMap() {
        return new ConcurrentSkipListMap<>(ContextSetComparator.descending());
    }

    /*
     * Nodes are inserted into the maps using Node#getContexts() as the key.
     * The context set keys are ordered according to the rules of ContextSetComparator.
     * The node values are ordered according to the priority rules defined in NodeComparator.
     *
     * We use our own "multimap"-like implementation here because guava's is not thread safe.
     */
    private final SortedMap<ImmutableContextSet, SortedSet<Node>> map = createMap();
    private final SortedMap<ImmutableContextSet, SortedSet<InheritanceNode>> inheritanceMap = createMap();

    /**
     * This lock is used whilst performing writes, but *not* reads.
     *
     * The maps themselves are thread safe, so for querying, we just allow
     * the read methods to do whatever they want without any locking.
     *
     * Readers can see partially inconsistent data, but this is fine - the data is only ever used for
     * querying, and the worst case scenario is that a query returns a node that has just been removed,
     * or doesn't return a node that has just been added.
     */
    private final Lock lock = new ReentrantLock();

    protected final PermissionHolder holder;
    private final InheritanceOrigin inheritanceOrigin;

    public NodeMapMutable(PermissionHolder holder, DataType type) {
        this.holder = holder;
        this.inheritanceOrigin = new InheritanceOrigin(holder.getIdentifier(), type);
    }

    @Override
    protected SortedMap<ImmutableContextSet, SortedSet<Node>> map() {
        return this.map;
    }

    @Override
    protected SortedMap<ImmutableContextSet, SortedSet<InheritanceNode>> inheritanceMap() {
        return this.inheritanceMap;
    }

    @Override
    protected ContextSatisfyMode defaultSatisfyMode() {
        return this.holder.getPlugin().getConfiguration().get(ConfigKeys.CONTEXT_SATISFY_MODE);
    }

    private Node addInheritanceOrigin(Node node) {
        Optional<InheritanceOriginMetadata> existing = node.getMetadata(InheritanceOriginMetadata.KEY);
        if (existing.isPresent() && existing.get().equals(this.inheritanceOrigin)) {
            return node;
        }

        return node.toBuilder().withMetadata(InheritanceOriginMetadata.KEY, this.inheritanceOrigin).build();
    }

    @Override
    public Difference<Node> add(Node nodeWithoutInheritanceOrigin) {
        Node node = addInheritanceOrigin(nodeWithoutInheritanceOrigin);

        ImmutableContextSet context = node.getContexts();
        Difference<Node> result = new Difference<>();

        this.lock.lock();
        try {
            SortedSet<Node> nodes = this.map.computeIfAbsent(context, VALUE_SET_SUPPLIER);

            // add the new node to the set - if it was already there, return
            if (!nodes.add(node)) {
                return result;
            }

            // mark that we added the node in the results
            result.recordChange(ChangeType.ADD, node);

            // remove any others that were in the set already with a different value/expiry time
            removeMatchingButNotSame(nodes.iterator(), node, result);

            // update the inheritanceMap too if necessary
            if (node instanceof InheritanceNode) {
                SortedSet<InheritanceNode> inhNodes = this.inheritanceMap.computeIfAbsent(context, INHERITANCE_VALUE_SET_SUPPLIER);
                // remove existing..
                inhNodes.removeIf(el -> node.equals(el, NodeEqualityPredicate.IGNORE_EXPIRY_TIME_AND_VALUE));
                // .. & add
                if (node.getValue()) {
                    inhNodes.add((InheritanceNode) node);
                }
            }

        } finally {
            this.lock.unlock();
        }

        return result;
    }

    @Override
    public Difference<Node> remove(Node node) {
        ImmutableContextSet context = node.getContexts();
        Difference<Node> result = new Difference<>();

        this.lock.lock();
        try {
            SortedSet<Node> nodes = this.map.get(context);
            if (nodes == null) {
                return result;
            }

            // remove any nodes that match, record to results
            removeMatching(nodes.iterator(), node, result);

            // update inheritance map too
            if (node instanceof InheritanceNode) {
                SortedSet<InheritanceNode> inhNodes = this.inheritanceMap.get(context);
                if (inhNodes != null) {
                    inhNodes.removeIf(el -> node.equals(el, NodeEqualityPredicate.IGNORE_EXPIRY_TIME_AND_VALUE));
                }
            }

        } finally {
            this.lock.unlock();
        }

        return result;
    }

    private static void removeMatching(Iterator<Node> it, Node node, Difference<Node> result) {
        while (it.hasNext()) {
            Node el = it.next();
            if (node.equals(el, NodeEqualityPredicate.IGNORE_EXPIRY_TIME_AND_VALUE)) {
                it.remove();
                result.recordChange(ChangeType.REMOVE, el);
            }
        }
    }

    private static void removeMatchingButNotSame(Iterator<Node> it, Node node, Difference<Node> result) {
        while (it.hasNext()) {
            Node el = it.next();
            if (el != node && node.equals(el, NodeEqualityPredicate.IGNORE_EXPIRY_TIME_AND_VALUE)) {
                it.remove();
                result.recordChange(ChangeType.REMOVE, el);
            }
        }
    }

    @Override
    public Difference<Node> removeExact(Node node) {
        ImmutableContextSet context = node.getContexts();
        Difference<Node> result = new Difference<>();

        this.lock.lock();
        try {
            SortedSet<Node> nodes = this.map.get(context);
            if (nodes == null) {
                return result;
            }

            // try to remove an exact match
            if (nodes.remove(node)) {
                // if we removed something, record to results
                result.recordChange(ChangeType.REMOVE, node);

                // update inheritance map too if necessary
                if (node instanceof InheritanceNode && node.getValue()) {
                    SortedSet<InheritanceNode> inhNodes = this.inheritanceMap.get(context);
                    if (inhNodes != null) {
                        inhNodes.remove(node);
                    }
                }
            }

        } finally {
            this.lock.unlock();
        }

        return result;
    }

    @Override
    public Difference<Node> removeIf(Predicate<? super Node> predicate) {
        Difference<Node> result = new Difference<>();

        this.lock.lock();
        try {
            for (SortedSet<Node> nodes : this.map.values()) {
                removeMatching(nodes.iterator(), predicate, result);
            }
        } finally {
            this.lock.unlock();
        }

        return result;
    }

    @Override
    public Difference<Node> removeIf(ContextSet contextSet, Predicate<? super Node> predicate) {
        ImmutableContextSet context = contextSet.immutableCopy();
        Difference<Node> result = new Difference<>();

        this.lock.lock();
        try {
            SortedSet<Node> nodes = this.map.get(context);
            if (nodes == null) {
                return result;
            }
            removeMatching(nodes.iterator(), predicate, result);
        } finally {
            this.lock.unlock();
        }

        return result;
    }

    private void removeMatching(Iterator<Node> it, Predicate<? super Node> predicate, Difference<Node> result) {
        while (it.hasNext()) {
            Node node = it.next();

            // if the predicate passes, remove the node from the set & record to results
            if (predicate.test(node)) {
                it.remove();
                result.recordChange(ChangeType.REMOVE, node);

                // update inheritance map too if necessary
                if (node instanceof InheritanceNode && node.getValue()) {
                    SortedSet<InheritanceNode> inhNodes = this.inheritanceMap.get(node.getContexts());
                    if (inhNodes != null) {
                        inhNodes.remove(node);
                    }
                }
            }
        }
    }

    @Override
    public Difference<Node> removeThenAdd(Node nodeToRemove, Node nodeToAdd) {
        if (nodeToAdd.equals(nodeToRemove)) {
            return new Difference<>();
        }

        this.lock.lock();
        try {
            return removeExact(nodeToRemove).mergeFrom(add(nodeToAdd));
        } finally {
            this.lock.unlock();
        }
    }

    @Override
    public Difference<Node> clear() {
        Difference<Node> result = new Difference<>();

        this.lock.lock();
        try {
            // log removals
            for (SortedSet<Node> nodes : this.map.values()) {
                result.recordChanges(ChangeType.REMOVE, nodes);
            }

            this.map.clear();
            this.inheritanceMap.clear();
        } finally {
            this.lock.unlock();
        }

        return result;
    }

    @Override
    public Difference<Node> clear(ContextSet contextSet) {
        ImmutableContextSet context = contextSet.immutableCopy();
        Difference<Node> result = new Difference<>();

        this.lock.lock();
        try {
            SortedSet<Node> removed = this.map.remove(context);
            if (removed != null) {
                result.recordChanges(ChangeType.REMOVE, removed);
                this.inheritanceMap.remove(context);
            }
        } finally {
            this.lock.unlock();
        }

        return result;
    }

    @Override
    public Difference<Node> setContent(Iterable<? extends Node> set) {
        return setContent(set, null);
    }

    public <T> Difference<Node> setContent(Iterable<? extends Node> set, @Nullable NodeMetadataKey<T> parentMetadata) {
        Difference<Node> diff = new Difference<>();
        Map<Node, T> metadata = parentMetadata == null ? Collections.emptyMap() : new HashMap<>();
        for (Node node : set) {
            diff.recordChange(ChangeType.ADD, node);
            if (parentMetadata != null && node instanceof InheritanceNode && node.getValue()) {
                node.getMetadata(parentMetadata).ifPresent(value -> metadata.putIfAbsent(node, value));
            }
        }

        this.lock.lock();
        try {
            // Equal nodes cancel in the diff, even when their storage metadata has changed.
            if (parentMetadata != null && !metadata.isEmpty()) {
                for (InheritanceNode current : inheritanceAsList()) {
                    T value = metadata.get(current);
                    if (value != null && !value.equals(current.getMetadata(parentMetadata).orElse(null))) {
                        replaceParent(current.toBuilder().withMetadata(parentMetadata, value).build());
                    }
                }
            }
            for (SortedSet<Node> nodes : this.map.values()) {
                diff.recordChanges(ChangeType.REMOVE, nodes);
            }
            return applyChanges(diff);
        } finally {
            this.lock.unlock();
        }
    }

    public <T> void updateParentMetadata(InheritanceNode parent, NodeMetadataKey<T> key, T value) {
        this.lock.lock();
        try {
            SortedSet<InheritanceNode> parents = this.inheritanceMap.get(parent.getContexts());
            if (parents != null && parents.stream().anyMatch(node -> node == parent)) {
                replaceParent(parent.toBuilder().withMetadata(key, value).build());
            }
        } finally {
            this.lock.unlock();
        }
    }

    private void replaceParent(InheritanceNode updated) {
        replace(this.map, updated);
        replace(this.inheritanceMap, updated);
    }

    // Publish a populated set so readers never see the parent disappear.
    private static <N extends Node> void replace(SortedMap<ImmutableContextSet, SortedSet<N>> map, N node) {
        SortedSet<N> copy = new ConcurrentSkipListSet<>(map.get(node.getContexts()));
        copy.remove(node);
        copy.add(node);
        map.put(node.getContexts(), copy);
    }

    @Override
    public Difference<Node> applyChanges(Difference<Node> changes) {
        Difference<Node> result = new Difference<>();

        this.lock.lock();
        try {
            for (Node n : changes.getRemoved()) {
                result.mergeFrom(removeExact(n));
            }
            for (Node n : changes.getAdded()) {
                result.mergeFrom(add(n));
            }
        } finally {
            this.lock.unlock();
        }

        return result;
    }

    @Override
    public Difference<Node> addAll(Iterable<? extends Node> set) {
        Difference<Node> result = new Difference<>();

        this.lock.lock();
        try {
            for (Node n : set) {
                result.mergeFrom(add(n));
            }
        } finally {
            this.lock.unlock();
        }

        return result;
    }

    @Override
    public Difference<Node> addAll(Stream<? extends Node> stream) {
        Difference<Node> result = new Difference<>();

        this.lock.lock();
        try {
            stream.forEach(n -> result.mergeFrom(add(n)));
        } finally {
            this.lock.unlock();
        }

        return result;
    }

}
