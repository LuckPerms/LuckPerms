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

import com.google.common.collect.ImmutableCollection;
import com.google.common.collect.ImmutableSet;
import me.lucko.luckperms.common.model.manager.group.GroupManager;
import me.lucko.luckperms.common.node.types.Inheritance;
import me.lucko.luckperms.common.util.Difference;
import net.luckperms.api.context.ContextSet;
import net.luckperms.api.context.ImmutableContextSet;
import net.luckperms.api.node.Node;
import net.luckperms.api.node.NodeType;
import net.luckperms.api.node.types.InheritanceNode;
import net.luckperms.api.query.QueryOptions;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * A forwarding {@link NodeMap} that records all mutations and keeps them in a log.
 */
public class RecordedNodeMap implements NodeMap {

    private final NodeMapMutable delegate;
    private final Lock lock = new ReentrantLock();
    private Difference<Node> changes = new Difference<>();

    public RecordedNodeMap(NodeMapMutable delegate) {
        this.delegate = delegate;
    }

    public NodeMapMutable bypass() {
        return this.delegate;
    }

    public void discardChanges() {
        this.lock.lock();
        try {
            this.changes.clear();
        } finally {
            this.lock.unlock();
        }
    }

    public void discardChangesAndReplaceContent(Iterable<? extends Node> set) {
        this.lock.lock();
        try {
            this.changes.clear();
            this.delegate.replaceContent(set);
        } finally {
            this.lock.unlock();
        }
    }

    public Difference<Node> exportChanges(Predicate<Difference<Node>> onlyIf) {
        this.lock.lock();
        try {
            Difference<Node> existing = this.changes;
            if (onlyIf.test(existing)) {
                this.changes = new Difference<>();
                return existing;
            }
            return null;
        } finally {
            this.lock.unlock();
        }
    }

    public Difference<Node> addDefaultNodeToChangeSet() {
        Difference<Node> diff = new Difference<>();
        diff.recordChange(Difference.ChangeType.ADD, Inheritance.builder(GroupManager.DEFAULT_GROUP_NAME).build());
        return record(map -> diff);
    }

    private Difference<Node> record(Function<NodeMap, Difference<Node>> func) {
        this.lock.lock();
        try {
            Difference<Node> result = func.apply(this.delegate);
            this.changes.mergeFrom(result);
            return result;
        } finally {
            this.lock.unlock();
        }
    }

    // delegate, but pass the result through #record(MutateResult)
    
    @Override
    public Difference<Node> add(Node nodeWithoutInheritanceOrigin) {
        return record(map -> map.add(nodeWithoutInheritanceOrigin));
    }

    @Override
    public Difference<Node> remove(Node node) {
        return record(map -> map.remove(node));
    }

    @Override
    public Difference<Node> removeExact(Node node) {
        return record(map -> map.removeExact(node));
    }

    @Override
    public Difference<Node> removeIf(Predicate<? super Node> predicate) {
        return record(map -> map.removeIf(predicate));
    }

    @Override
    public Difference<Node> removeIf(ContextSet contextSet, Predicate<? super Node> predicate) {
        return record(map -> map.removeIf(contextSet, predicate));
    }

    @Override
    public Difference<Node> removeThenAdd(Node nodeToRemove, Node nodeToAdd) {
        return record(map -> map.removeThenAdd(nodeToRemove, nodeToAdd));
    }

    @Override
    public Difference<Node> clear() {
        return record(map -> map.clear());
    }

    @Override
    public Difference<Node> clear(ContextSet contextSet) {
        return record(map -> map.clear(contextSet));
    }

    @Override
    public Difference<Node> setContent(Iterable<? extends Node> set) {
        return record(map -> map.setContent(set));
    }

    @Override
    public Difference<Node> applyChanges(Difference<Node> changes) {
        return record(map -> map.applyChanges(changes));
    }

    @Override
    public Difference<Node> addAll(Iterable<? extends Node> set) {
        return record(map -> map.addAll(set));
    }

    @Override
    public Difference<Node> addAll(Stream<? extends Node> stream) {
        return record(map -> map.addAll(stream));
    }

    // just plain delegation

    @Override public boolean isEmpty() { return this.delegate.isEmpty(); }
    @Override public int size() { return this.delegate.size(); }
    @Override public List<Node> asList() { return this.delegate.asList(); }
    @Override public LinkedHashSet<Node> asSet() { return this.delegate.asSet(); }
    @Override public SortedSet<Node> asSortedSet() { return this.delegate.asSortedSet(); }
    @Override public ImmutableSet<Node> asImmutableSet() { return this.delegate.asImmutableSet(); }
    @Override public Map<ImmutableContextSet, Collection<Node>> asMap() { return this.delegate.asMap(); }
    @Override public List<InheritanceNode> inheritanceAsList() { return this.delegate.inheritanceAsList(); }
    @Override public LinkedHashSet<InheritanceNode> inheritanceAsSet() { return this.delegate.inheritanceAsSet(); }
    @Override public SortedSet<InheritanceNode> inheritanceAsSortedSet() { return this.delegate.inheritanceAsSortedSet(); }
    @Override public ImmutableSet<InheritanceNode> inheritanceAsImmutableSet() { return this.delegate.inheritanceAsImmutableSet(); }
    @Override public Map<ImmutableContextSet, Collection<InheritanceNode>> inheritanceAsMap() { return this.delegate.inheritanceAsMap(); }
    @Override public void forEach(Consumer<? super Node> consumer) { this.delegate.forEach(consumer); }
    @Override public void forEach(QueryOptions filter, Consumer<? super Node> consumer) { this.delegate.forEach(filter, consumer); }
    @Override public void copyTo(Collection<? super Node> collection) { this.delegate.copyTo(collection); }
    @Override public void copyTo(ImmutableCollection.Builder<? super Node> collection) { this.delegate.copyTo(collection); }
    @Override public void copyTo(Collection<? super Node> collection, QueryOptions filter) { this.delegate.copyTo(collection, filter); }
    @Override public <T extends Node> void copyTo(Collection<? super T> collection, NodeType<T> type, QueryOptions filter) { this.delegate.copyTo(collection, type, filter); }
    @Override public void copyInheritanceNodesTo(Collection<? super InheritanceNode> collection) { this.delegate.copyInheritanceNodesTo(collection); }
    @Override public void copyInheritanceNodesTo(ImmutableCollection.Builder<? super InheritanceNode> collection) { this.delegate.copyInheritanceNodesTo(collection); }
    @Override public void copyInheritanceNodesTo(Collection<? super InheritanceNode> collection, QueryOptions filter) { this.delegate.copyInheritanceNodesTo(collection, filter); }
    @Override public Collection<Node> nodesInContext(ContextSet context) { return this.delegate.nodesInContext(context); }
    @Override public Collection<InheritanceNode> inheritanceNodesInContext(ContextSet context) { return this.delegate.inheritanceNodesInContext(context); }
    
}
