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

import fr.fidorial.entity.player.Player;
import me.lucko.luckperms.common.context.manager.SimpleContextManager;
import me.lucko.luckperms.fidorial.LPFidorialPlugin;
import net.luckperms.api.query.OptionKey;
import net.luckperms.api.query.QueryOptions;

import java.util.UUID;

public class FidorialContextManager extends SimpleContextManager<Player, Player> {
    public static final OptionKey<Boolean> OPERATOR_OPTION = OptionKey.of("operator", Boolean.class);

    public FidorialContextManager(final LPFidorialPlugin plugin) {
        super(plugin, Player.class, Player.class);
    }

    @Override
    public UUID getUniqueId(final Player player) {
        return player.uuid();
    }

    @Override
    public void customizeQueryOptions(final Player subject, final QueryOptions.Builder builder) {
        if (subject.isOperator()) {
            builder.option(OPERATOR_OPTION, true);
        }
    }
}
