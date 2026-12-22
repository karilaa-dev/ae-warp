package dev.karilaa.aewarp;

import static dev.karilaa.aewarp.ChestMenu.*;
import static dev.karilaa.aewarp.Messages.*;
import static dev.karilaa.aewarp.Visibility.*;
import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

final class WarpMenus {
    private static final int PAGE_SIZE = 28;
    private final WarpIndex index;
    private final WarpActions actions;
    private final WarpTravel travel;
    private final WarpDialogs dialogs;
    private final boolean hybrid;

    WarpMenus(WarpIndex index, WarpActions actions, WarpTravel travel, WarpDialogs dialogs, boolean hybrid) {
        this.index = index;
        this.actions = actions;
        this.travel = travel;
        this.dialogs = dialogs;
        this.hybrid = hybrid;
    }

    void home(Player player) {
        if (hybrid) dialogs.home(player, this);
        else global(player);
    }

    void help(Player player) {
        if (hybrid) dialogs.help(player, () -> home(player));
        else Messages.help(player);
    }

    void defaults(Player player) {
        if (hybrid) {
            dialogs.defaults(player, () -> home(player));
        } else {
            Visibility current = index.defaultFor(player.getUniqueId());
            Lang lang = Lang.of(player);
            player.sendMessage(lang.line("chat.default.current", GRAY, lang.tr(current.key))
                    .append(text("  ")).append(defaultLinks(lang)));
        }
    }

    void search(Player player) {
        search(player, WarpSearch.EMPTY, () -> home(player));
    }

    private void search(Player player, WarpSearch previous, Runnable back) {
        dialogs.search(player, previous, query -> browse(player, new Listing("search.results", "",
                () -> query.results(index, player.getUniqueId()), () -> search(player, query, back)), 0), back);
    }

    void global(Player player) {
        browse(player, new Listing("list.global", "", index::published, null), 0);
    }

    void mine(Player player) {
        profile(player, player.getUniqueId(), player.getName(), hybrid ? null : () -> global(player));
    }

    void profile(Player player, String nickname) {
        Optional<UUID> owner = resolve(player, nickname);
        if (owner.isEmpty()) {
            error(player, "error.profile");
            return;
        }
        profile(player, owner.get(), nickname, () -> players(player));
    }

    Optional<UUID> resolve(Player player, String nickname) {
        Player online = player.getServer().getPlayerExact(nickname);
        if (online != null) return Optional.of(online.getUniqueId());
        return index.playerId(player.getUniqueId(), nickname);
    }

    private void profile(Player player, UUID owner, String name, Runnable back) {
        UUID viewer = player.getUniqueId();
        String key = viewer.equals(owner) ? "list.mine" : "list.profile";
        browse(player, new Listing(key, name, () -> index.profile(viewer, owner), back), 0);
    }

    void choose(Player player, String name) {
        UUID viewer = player.getUniqueId();
        browse(player, new Listing("list.choose", "", () -> index.matches(viewer, name),
                hybrid ? null : () -> global(player)), 0);
    }

    void all(Player player, boolean unpublishedOnly) {
        all(player, unpublishedOnly, hybrid ? null : () -> players(player));
    }

    private void all(Player player, boolean unpublishedOnly, Runnable back) {
        String key = unpublishedOnly ? "list.unpublished" : "list.all";
        browse(player, new Listing(key, "", () -> index.browse(unpublishedOnly), back), 0);
    }

    void players(Player player) {
        players(player, 0);
    }

    private void players(Player player, int requested) {
        Lang lang = Lang.of(player);
        List<WarpIndex.Profile> entries = index.players(player.getUniqueId());
        Page page = Page.of(entries.size(), requested);
        var menu = new ChestMenu(player, 6, lang.tr("list.players") + page.suffix());
        Runnable reload = () -> players(player, page.number());
        menu.frame(0);
        menu.frame(5);
        menu.button(0, item(Material.COMPASS, AQUA, lang.tr("list.global")), () -> global(player));
        menu.button(2, item(Material.BOOKSHELF, GREEN, lang.tr("list.all"),
                lang.line("list.all.hint", GRAY), lang.line("list.excludes.hidden", DARK_GRAY)),
                () -> all(player, false, reload));
        menu.button(4, item(Material.NAME_TAG, GOLD, lang.tr("list.unpublished"),
                lang.line("list.unpublished.hint", GRAY), lang.line("list.excludes.hidden", DARK_GRAY)),
                () -> all(player, true, reload));
        menu.button(6, item(Material.SPYGLASS, AQUA, lang.tr("list.find"),
                lang.line("list.find.hint", GRAY), lang.line("list.find.command", DARK_GRAY)),
                () -> dialogs.profile(player, name -> profile(player, name), reload));
        menu.button(8, item(Material.ENDER_CHEST, LIGHT_PURPLE, lang.tr("list.mine")), () -> mine(player));
        int first = page.number() * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE && first + i < entries.size(); i++) {
            WarpIndex.Profile owner = entries.get(first + i);
            menu.button(slot(i), playerHead(player, owner), () -> profile(player, owner.id(), owner.name(), reload));
        }
        if (entries.isEmpty()) {
            menu.button(22, item(Material.MAP, GRAY, lang.tr("list.no.players"),
                    lang.line("list.empty.return", YELLOW)), () -> global(player));
        }
        footer(player, menu, page, "list.players.count", n -> players(player, n), hybrid ? null : () -> global(player));
        dialogs.invalidate(player);
        menu.open(player);
    }

    static ItemStack playerHead(Player viewer, WarpIndex.Profile owner) {
        Lang lang = Lang.of(viewer);
        ItemStack head = item(Material.PLAYER_HEAD, AQUA, owner.name(),
                lang.line("list.player.count", GRAY, owner.count()), lang.line("list.player.open", YELLOW));
        head.setData(DataComponentTypes.PROFILE, headProfile(viewer, owner));
        return head;
    }

    private static ResolvableProfile headProfile(Player viewer, WarpIndex.Profile owner) {
        Player online = viewer.getServer().getPlayer(owner.id());
        if (online != null && viewer.canSee(online)) {
            var profile = online.getPlayerProfile();
            if (profile.hasTextures()) return ResolvableProfile.resolvableProfile(profile);
        }
        // A single identifier lets the client resolve and cache the skin. Supplying both
        // UUID and name would freeze an empty profile. Offline-mode UUIDs are local to the server.
        var profile = ResolvableProfile.resolvableProfile();
        if (owner.id().version() == 3 && owner.name().matches("[A-Za-z0-9_]{1,16}")) {
            return profile.name(owner.name()).build();
        }
        return profile.uuid(owner.id()).build();
    }

    private record Listing(String key, String nickname, Supplier<List<Warp>> load, Runnable back) {}

    private record Page(int number, int pages, int count) {
        static Page of(int count, int requested) {
            int pages = Math.max(1, Math.ceilDiv(count, PAGE_SIZE));
            return new Page(Math.clamp(requested, 0, pages - 1), pages, count);
        }

        String suffix() {
            return pages > 1 ? "  " + (number + 1) + "/" + pages : "";
        }
    }

    private static int slot(int i) {
        return 10 + (i / 7) * 9 + i % 7;
    }

    private void browse(Player player, Listing listing, int requested) {
        Lang lang = Lang.of(player);
        List<Warp> warps = listing.load().get();
        Page page = Page.of(warps.size(), requested);
        var menu = new ChestMenu(player, 6, lang.tr(listing.key(), listing.nickname()) + page.suffix());
        Runnable reload = () -> browse(player, listing, page.number());
        boolean global = listing.key().equals("list.global");
        boolean mine = listing.key().equals("list.mine");
        boolean inProfile = listing.key().equals("list.profile");
        boolean results = listing.key().equals("search.results");
        menu.frame(0);
        menu.frame(5);
        menu.button(0, selected(item(Material.COMPASS, AQUA, lang.tr("list.global"),
                lang.line("list.global.hint", GRAY)), global), () -> global(player));
        menu.button(2, selected(item(Material.ENDER_CHEST, LIGHT_PURPLE, lang.tr("list.mine"),
                lang.line("list.mine.hint", GRAY),
                lang.line("list.mine.settings", YELLOW)), mine), () -> mine(player));
        menu.button(4, item(Material.LIME_DYE, GREEN, lang.tr("list.add"),
                lang.line("list.add.hint", GRAY),
                lang.line("list.add.command", DARK_GRAY)), () -> create(player, reload));
        menu.button(6, item(Material.SPYGLASS, AQUA, lang.tr("list.players"),
                lang.line("list.players.hint", GRAY), lang.line("list.players.search", YELLOW)), click -> {
            if (click == ClickType.LEFT) players(player);
            else dialogs.profile(player, name -> profile(player, name), reload);
        });
        if (hybrid) {
            menu.button(8, item(Material.WRITABLE_BOOK, GOLD, lang.tr("search.title"),
                    lang.line("search.hint", GRAY)), results ? listing.back() : () -> search(player, WarpSearch.EMPTY, reload));
        } else {
            boolean hidden = index.defaultFor(player.getUniqueId()) == HIDDEN;
            menu.button(8, item(hidden ? Material.IRON_DOOR : Material.OAK_DOOR, GOLD,
                    lang.tr(hidden ? "list.hide.on" : "list.hide.off"),
                    lang.line(hidden ? "list.hide.hidden" : "list.hide.profile", GRAY),
                    lang.line("list.hide.existing", GRAY),
                    lang.line("list.hide.toggle", YELLOW)), () ->
                    actions.setDefault(player, !hidden, () -> {
                        if (menu.showing(player)) reload.run();
                    }));
        }

        int first = page.number() * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE && first + i < warps.size(); i++) {
            Warp warp = warps.get(first + i);
            menu.button(slot(i), card(player, warp, inProfile), click -> {
                if (!index.isCurrent(player.getUniqueId(), warp)) {
                    error(player, "error.changed");
                    reload.run();
                } else if (click == ClickType.LEFT) {
                    player.closeInventory();
                    travel.go(player, warp);
                } else if (warp.ownerId().equals(player.getUniqueId())) {
                    edit(player, warp, reload);
                } else if (inProfile) {
                    listing.back().run();
                } else {
                    profile(player, warp.ownerId(), warp.ownerName(), reload);
                }
            });
        }
        if (warps.isEmpty()) {
            if (results) {
                menu.button(22, item(Material.MAP, GRAY, lang.tr("search.empty"),
                        lang.line("search.retry", YELLOW)), listing.back());
            } else if (mine) {
                menu.button(22, item(Material.MAP, GREEN, lang.tr("list.empty.mine"),
                        lang.line("list.empty.mine.hint", GRAY)), () -> create(player, reload));
            } else if (global) {
                menu.button(22, item(Material.MAP, GOLD, lang.tr("list.empty.global"),
                        lang.line("list.empty.global.mine", GRAY),
                        lang.line("list.empty.global.publish", GRAY)), () -> mine(player));
            } else {
                menu.button(22, item(Material.MAP, GRAY, lang.tr("list.empty.profile"),
                        lang.line("list.empty.return", YELLOW)), () -> global(player));
            }
        }

        footer(player, menu, page, "list.count", n -> browse(player, listing, n), listing.back());
        dialogs.invalidate(player);
        menu.open(player);
    }

    private void footer(Player player, ChestMenu menu, Page page, String countKey, IntConsumer navigate, Runnable back) {
        Lang lang = Lang.of(player);
        int n = page.number();
        if (n > 0) menu.button(45, item(Material.ARROW, AQUA, lang.tr("list.prev")),
                () -> navigate.accept(n - 1));
        if (n + 1 < page.pages()) menu.button(53, item(Material.ARROW, AQUA, lang.tr("list.next")),
                () -> navigate.accept(n + 1));
        if (back != null) {
            menu.button(47, item(Material.ARROW, AQUA, lang.tr("button.back")), back);
        } else if (hybrid) {
            menu.button(47, item(Material.NETHER_STAR, AQUA, lang.tr("dialog.home")), () -> home(player));
        } else {
            menu.button(47, item(Material.BOOK, GOLD, lang.tr("list.help"),
                    lang.line("card.left", GRAY), lang.line("list.help.right", GRAY),
                    lang.line("list.help.commands", YELLOW)), () -> {
                player.closeInventory();
                help(player);
            });
        }
        menu.button(49, item(Material.CLOCK, AQUA, lang.tr("list.refresh"),
                lang.line(countKey, GRAY, page.count(), n + 1, page.pages())), () -> navigate.accept(n));
        menu.button(51, item(Material.BARRIER, RED, lang.tr("list.close")), () -> player.closeInventory());
    }

    static Material worldIcon(Destination point) {
        return switch (point.worldKey()) {
            case "minecraft:overworld" -> Material.GRASS_BLOCK;
            case "minecraft:the_nether" -> Material.NETHERRACK;
            case "minecraft:the_end" -> Material.END_STONE;
            default -> Material.LODESTONE;
        };
    }

    private ItemStack card(Player viewer, Warp warp, boolean inProfile) {
        Lang lang = Lang.of(viewer);
        Destination point = warp.destination();
        boolean loaded = viewer.getServer().getWorld(point.worldId()) != null;
        boolean owner = viewer.getUniqueId().equals(warp.ownerId());
        return item(loaded ? worldIcon(point) : Material.GRAY_CONCRETE, color(warp.visibility()), warp.name(),
                text(warp.ownerName(), WHITE).append(text("  ")).append(lang.line(warp.visibility().key, color(warp.visibility()))),
                text(point.worldKey(), GRAY), text(point.coordinates(), GRAY),
                lang.line(loaded ? "card.left" : "card.unloaded", loaded ? AQUA : RED),
                lang.line(owner ? "card.settings" : inProfile ? "card.back" : "card.profile", YELLOW));
    }

    void create(Player player) {
        create(player, () -> mine(player));
    }

    void create(Player player, Runnable back) {
        if (!allowed(player, CREATE)) return;
        dialogs.create(player, warp -> edit(player, warp), back);
    }

    void edit(Player player, Warp warp) {
        edit(player, warp, () -> mine(player));
    }

    private void edit(Player player, Warp warp, Runnable back) {
        if (hybrid) {
            dialogs.edit(player, warp, back);
            return;
        }
        if (!warp.ownerId().equals(player.getUniqueId()) || !index.isCurrent(player.getUniqueId(), warp)) {
            error(player, "error.unavailable");
            return;
        }
        Lang lang = Lang.of(player);
        var menu = new ChestMenu(player, 4, lang.tr("edit.title"));
        menu.frame(0);
        menu.frame(3);
        menu.button(4, item(Material.ENDER_PEARL, AQUA, warp.name(),
                text(warp.destination().worldKey(), GRAY), text(warp.destination().coordinates(), GRAY),
                lang.line("edit.teleport", YELLOW)), () -> {
            player.closeInventory();
            travel.go(player, warp);
        });
        visibilityButton(menu, player, warp, back, 11, HIDDEN, Material.IRON_DOOR);
        visibilityButton(menu, player, warp, back, 13, PROFILE, Material.NAME_TAG);
        visibilityButton(menu, player, warp, back, 15, PUBLIC, Material.BEACON);
        menu.button(21, item(Material.LODESTONE, GOLD, lang.tr("edit.move"),
                lang.line("edit.move.hint", GRAY),
                lang.line("edit.confirm", YELLOW)), () -> confirm(player, warp, false, back));
        menu.button(23, item(Material.LAVA_BUCKET, RED, lang.tr("edit.remove"),
                lang.line("edit.confirm", GRAY)), () -> confirm(player, warp, true, back));
        menu.button(31, item(Material.ARROW, AQUA, lang.tr("button.back")), back);
        dialogs.invalidate(player);
        menu.open(player);
    }

    private void visibilityButton(ChestMenu menu, Player player, Warp warp, Runnable back,
                                  int slot, Visibility next, Material icon) {
        Lang lang = Lang.of(player);
        boolean current = warp.visibility() == next;
        menu.button(slot, selected(item(icon, color(next), lang.tr(next.key + ".action"),
                lang.line(next.key + ".hint", GRAY),
                lang.line(current ? "visibility.current" : "visibility.pick", current ? GREEN : YELLOW)), current),
                () -> {
                    if (!current) actions.visibility(player, warp, next, updated -> {
                        if (menu.showing(player)) edit(player, updated, back);
                    });
                });
    }

    static NamedTextColor color(Visibility visibility) {
        return switch (visibility) {
            case HIDDEN -> LIGHT_PURPLE;
            case PROFILE -> AQUA;
            case PUBLIC -> GREEN;
        };
    }

    void confirmDelete(Player player, Warp warp) {
        confirm(player, warp, true, () -> mine(player));
    }

    private void confirm(Player player, Warp warp, boolean delete, Runnable back) {
        if (hybrid) {
            dialogs.confirm(player, warp, delete, back);
            return;
        }
        Lang lang = Lang.of(player);
        String key = delete ? "confirm.delete" : "confirm.move";
        var menu = new ChestMenu(player, 3, lang.tr(key + ".title"));
        Runnable done = () -> {
            if (menu.showing(player)) back.run();
        };
        menu.button(11, item(Material.RED_CONCRETE, RED, lang.tr(key, warp.name()),
                lang.line(key + ".hint", GRAY)),
                () -> {
                    if (delete) actions.delete(player, warp, done);
                    else actions.move(player, warp, done);
                });
        menu.button(15, item(Material.LIME_CONCRETE, GREEN, lang.tr("confirm.cancel")), () -> edit(player, warp, back));
        dialogs.invalidate(player);
        menu.open(player);
    }
}
