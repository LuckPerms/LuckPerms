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

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import fr.fidorial.command.CommandSource;
import fr.fidorial.command.Commands;
import me.lucko.luckperms.common.command.CommandManager;
import me.lucko.luckperms.common.command.utils.ArgumentTokenizer;
import me.lucko.luckperms.common.sender.Sender;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

public class FidorialCommandExecutor extends CommandManager implements Command<CommandSource>, SuggestionProvider<CommandSource> {
    private static final String COMMAND_NAME = "luckperms";
    private static final Set<String> COMMAND_ALIASES = Set.of("lp", "perm", "perms", "permission", "permissions");

    private final LPFidorialPlugin plugin;

    public FidorialCommandExecutor(final LPFidorialPlugin plugin) {
        super(plugin);
        this.plugin = plugin;
    }

    public void register() {
        this.plugin.getBootstrap().getServer().commands().register(
                this.plugin.getLoader().getContext().meta(),
                Commands.literal(COMMAND_NAME)
                        .executes(this)
                        .then(Commands.argument("args", StringArgumentType.greedyString())
                                .suggests(this)
                                .executes(this)
                        ),
                COMMAND_ALIASES
        );
    }

    @Override
    public int run(final CommandContext<CommandSource> context) {
        final Sender sender = this.plugin.getSenderFactory().wrap(context.getSource().sender());

        final String buffer = context.getInput().substring(context.getRange().getStart());
        final List<String> arguments = ArgumentTokenizer.EXECUTE.tokenizeInput(buffer);
        final String label = arguments.remove(0);

        executeCommand(sender, label, arguments);
        return Command.SINGLE_SUCCESS;
    }

    @Override
    public CompletableFuture<Suggestions> getSuggestions(final CommandContext<CommandSource> context, SuggestionsBuilder builder) {
        final Sender sender = this.plugin.getSenderFactory().wrap(context.getSource().sender());

        int idx = builder.getStart();

        final String buffer = builder.getInput().substring(idx);
        idx += buffer.length();

        final List<String> arguments = ArgumentTokenizer.TAB_COMPLETE.tokenizeInput(buffer);
        if (!arguments.isEmpty()) {
            idx -= arguments.get(arguments.size() - 1).length();
        }

        final List<String> completions = tabCompleteCommand(sender, arguments);

        // Offset the builder from the current string range so suggestions are placed in the right spot
        builder = builder.createOffset(idx);
        for (final String completion : completions) {
            builder.suggest(completion);
        }
        return builder.buildFuture();
    }
}
