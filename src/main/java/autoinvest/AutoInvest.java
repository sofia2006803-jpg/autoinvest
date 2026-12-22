package autoinvest;

import com.mojang.brigadier.arguments.LongArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.scoreboard.*;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public class AutoInvest implements ClientModInitializer {
    private static final Pattern MONEY = Pattern.compile("Монет:\\s*(\\d[\\d,. ]*)");
    private long amount = 0;          // 0 = выключено
    private long balanceAtSend = -1;  // -1 = не ждём ответа
    private int waitTicks = 0;

    @Override
    public void onInitializeClient() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
            literal("autoinvest")
                .then(literal("stop").executes(c -> {
                    reset();
                    c.getSource().sendFeedback(Text.literal("AutoInvest выключен"));
                    return 1;
                }))
                .then(argument("amount", LongArgumentType.longArg(1)).executes(c -> {
                    reset();
                    amount = LongArgumentType.getLong(c, "amount");
                    c.getSource().sendFeedback(Text.literal("AutoInvest включён: " + amount));
                    return 1;
                }))));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> reset());
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void reset() {
        amount = 0;
        balanceAtSend = -1;
        waitTicks = 0;
    }

    private void tick(MinecraftClient client) {
        if (amount == 0 || client.player == null || client.world == null) return;
        long balance = readBalance(client);
        if (balance < 0) return;

        if (balanceAtSend >= 0) {
            if (balance <= balanceAtSend - amount / 2) {
                balanceAtSend = -1; // деньги списались
            } else if (++waitTicks > 20 * 30) {
                reset();
                client.player.sendMessage(Text.literal("AutoInvest: деньги не списались, выключаюсь"), false);
            }
            return;
        }
        if (balance >= amount) {
            client.player.networkHandler.sendChatCommand("clan invest " + amount);
            balanceAtSend = balance;
            waitTicks = 0;
        }
    }

    private long readBalance(MinecraftClient client) {
        Scoreboard board = client.world.getScoreboard();
        ScoreboardObjective objective = board.getObjectiveForSlot(ScoreboardDisplaySlot.SIDEBAR);
        if (objective == null) return -1;
        for (ScoreboardEntry entry : board.getScoreboardEntries(objective)) {
            Team team = board.getScoreHolderTeam(entry.owner());
            String line = Formatting.strip(Team.decorateName(team, entry.name()).getString());
            Matcher m = MONEY.matcher(line);
            if (m.find()) {
                try {
                    return Long.parseLong(m.group(1).replaceAll("\\D", ""));
                } catch (NumberFormatException e) {
                    return -1;
                }
            }
        }
        return -1;
    }
}
