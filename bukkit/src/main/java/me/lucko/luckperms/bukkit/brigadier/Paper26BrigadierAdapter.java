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

package me.lucko.luckperms.bukkit.brigadier;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import me.lucko.commodore.file.ArgumentTypeParser;
import me.lucko.commodore.file.BrigadierArgumentTypeParser;
import me.lucko.commodore.file.CommodoreFileReader;
import me.lucko.commodore.file.ParseException;
import me.lucko.commodore.file.TokenStream;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Internal runtime adapter: Paper exposes no public primitive argument conversion API.
 */
final class Paper26BrigadierAdapter {
    static Paper26BrigadierAdapter create(ClassLoader loader) throws ReflectiveOperationException {
        try {
            Class.forName("net.minecraft.commands.arguments.SerializableArgument", true, loader);
        } catch (ClassNotFoundException e) {
            return null;
        }
        // Once the marker exists, incompatible internals must fail rather than use legacy serialization.
        return new Paper26BrigadierAdapter(loader);
    }

    private final CommodoreFileReader reader;
    private final Field customSuggestions;
    private final Object askServer;

    private Paper26BrigadierAdapter(ClassLoader loader) throws ReflectiveOperationException {
        Method mapper = Class.forName("io.papermc.paper.command.brigadier.argument.SerializableArgumentMapper", true, loader)
                .getMethod("serializableOrThrow", ArgumentType.class);
        this.reader = CommodoreFileReader.builder().withArgumentTypeParser(new ArgumentTypeParser() {
            @Override
            public boolean canParse(String namespace, String name) {
                return BrigadierArgumentTypeParser.INSTANCE.canParse(namespace, name);
            }

            @Override
            public ArgumentType<?> parse(String namespace, String name, TokenStream tokens) throws ParseException {
                ArgumentType<?> argument = BrigadierArgumentTypeParser.INSTANCE.parse(namespace, name, tokens);
                try {
                    return (ArgumentType<?>) mapper.invoke(null, argument);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException("Unable to serialize Paper command argument", e);
                }
            }
        }).build();
        Object instance = Class.forName("net.minecraft.commands.suggestions.AskServer", true, loader)
                .getField("INSTANCE").get(null);
        this.askServer = Class.forName("net.minecraft.commands.suggestions.CustomSuggestion", true, loader)
                .getMethod("toBrigadier").invoke(instance);
        this.customSuggestions = ArgumentCommandNode.class.getDeclaredField("customSuggestions");
        this.customSuggestions.setAccessible(true);
    }

    CommodoreFileReader reader() {
        return this.reader;
    }

    void restoreSuggestions(CommandNode<?> node) throws IllegalAccessException {
        // Commodore overwrites suggestions during registration. Only its client tree is changed;
        // ASK_SERVER keeps completion on the live Bukkit dispatcher.
        if (node instanceof ArgumentCommandNode) {
            this.customSuggestions.set(node, this.askServer);
        }
        for (CommandNode<?> child : node.getChildren()) {
            restoreSuggestions(child);
        }
    }
}
