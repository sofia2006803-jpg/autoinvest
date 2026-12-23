package autoinvest;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.scoreboard.*;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public class AutoInvest implements ClientModInitializer {
    private static final Pattern MONEY = Pattern.compile("Монет:\\s*(\\d[\\d,. ]*)");
    private boolean enabled = false;
    private boolean pending = false;  // надо вложить деньги
    private long sent = -1;           // сколько отправили, -1 = ещё не отправляли
    private int lastDuration = -1;    // -1 = ещё не знаем
    private int wait = 0;

    @Override
    public void onInitializeClient() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
            literal("autoinvest")
                .then(literal("on").executes(c -> {
                    reset();
                    enabled = true;
                    c.getSource().sendFeedback(Text.literal("AutoInvest включён"));
                    return 1;
                }))
                .then(literal("stop").executes(c -> {
                    reset();
                    c.getSource().sendFeedback(Text.literal("AutoInvest выключен"));
                    return 1;
                }))));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> reset());
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void reset() {
        enabled = false;
        pending = false;
        sent = -1;
        lastDuration = -1;
        wait = 0;
    }

    private void tick(MinecraftClient client) {
        if (!enabled || client.player == null || client.world == null) return;

        StatusEffectInstance effect = client.player.getStatusEffect(StatusEffects.INVISIBILITY);
        int duration = effect == null ? 0 : effect.getDuration();
        if (lastDuration >= 0 && duration > lastDuration + 100) { // выпили зелье
            pending = true;
            sent = -1;
            wait = 20;
        }
        lastDuration = duration;

        if (!pending) return;
        long balance = readBalance(client);
        if (sent > 0 && balance >= 0 && balance < sent / 2) { // деньги списались
            pending = false;
            return;
        }
        if (wait > 0) {
            wait--;
            return;
        }
        if (balance > 0) {
            client.player.networkHandler.sendChatCommand("clan invest " + balance);
            sent = balance;
            wait = 20 * 60; // не списались - повторим через минуту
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
