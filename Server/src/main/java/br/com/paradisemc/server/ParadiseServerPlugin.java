package br.com.paradisemc.server;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

public final class ParadiseServerPlugin extends JavaPlugin {

    @Override
    public void onEnable() {
        getLogger().info("ParadiseServer ativado.");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!command.getName().equalsIgnoreCase("server")) return false;

        if (!sender.hasPermission("paradiseserver.announce")) {
            sender.sendMessage(Component.text("Você não tem permissão para usar este comando.")
                    .color(NamedTextColor.RED));
            return true;
        }

        if (args.length < 2 || !args[0].equalsIgnoreCase("msg")) {
            sender.sendMessage(Component.text("Use: /server msg <texto>")
                    .color(NamedTextColor.RED));
            return true;
        }

        String message = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)).trim();
        message = message.replaceAll("[\\p{Cntrl}&&[^\\t]]", "");
        if (message.isBlank()) {
            sender.sendMessage(Component.text("Escreva o texto do anúncio.")
                    .color(NamedTextColor.RED));
            return true;
        }
        if (message.length() > 256) {
            sender.sendMessage(Component.text("O anúncio pode ter no máximo 256 caracteres.")
                    .color(NamedTextColor.RED));
            return true;
        }

        Component announcement = Component.empty()
                .append(Component.text("ParadiseMc Server: ", NamedTextColor.RED, TextDecoration.BOLD))
                .append(Component.text(message, NamedTextColor.RED, TextDecoration.BOLD))
                .append(Component.text("!!!", NamedTextColor.RED, TextDecoration.BOLD))
                .append(Component.newline())
                .append(Component.text("Ass: staff", NamedTextColor.RED, TextDecoration.BOLD));

        getServer().broadcast(announcement);
        getLogger().info("Anúncio enviado por " + sender.getName() + ": " + message);
        return true;
    }
}
