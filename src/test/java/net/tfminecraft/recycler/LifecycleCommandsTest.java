package net.tfminecraft.recycler;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import net.tfminecraft.recycler.command.*;
import net.tfminecraft.recycler.manager.*;
import net.tfminecraft.recycler.ownership.ReturnStore;
import net.tfminecraft.tlibs.feedback.MessageType;
import org.bukkit.*;
import org.bukkit.command.*;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

class LifecycleCommandsTest extends TestSupport {
  private static final String OFFLINE = "%s is offline. Their items are returned once the living character that owns them is played.";

  @Test
  void commandsEnforcePermissionsReloadListAndReturnEscrow() {
    var commands = new CommandManager();
    var sender = mock(CommandSender.class);
    var command = mock(Command.class);
    assertTrue(commands.onCommand(sender, command, "recycler", new String[] {}));
    sent.assertSent(sender, MessageType.ERROR, "You don't have permission to do that.");
    assertTrue(commands.onTabComplete(sender, command, "recycler", new String[] {""}).isEmpty());
    when(sender.hasPermission("recycler.admin")).thenReturn(true);
    for (String[] args :
        List.of(
            new String[] {},
            new String[] {"reload"},
            new String[] {"unknown"},
            new String[] {"escrow"},
            new String[] {"escrow", "unknown"},
            new String[] {"escrow", "return"})) commands.onCommand(sender, command, "r", args);
    when(plugin.reloadAll()).thenReturn(true);
    commands.onCommand(sender, command, "r", new String[] {"reload"});
    verify(plugin, times(2)).reloadAll();
    sent.assertSent(sender, MessageType.USAGE, "/recycler reload\n/recycler escrow list\n/recycler escrow return <player>");
    sent.assertSent(sender, MessageType.STAFF, "Reload failed. Check the console.");
    sent.assertSent(sender, MessageType.STAFF, "Settings reloaded.");
    var escrow = mock(EscrowManager.class);
    when(plugin.getEscrowManager()).thenReturn(escrow);
    var player = server.addPlayer("Alice");
    var offline = server.getOfflinePlayer(UUID.randomUUID());
    when(escrow.listMemoryEscrowPlayerIds())
        .thenReturn(List.of(player.getUniqueId(), offline.getUniqueId()));
    when(escrow.listPendingPlayerIds())
        .thenReturn(List.of(player.getUniqueId(), offline.getUniqueId()));
    try (var bukkit = mockStatic(Bukkit.class, CALLS_REAL_METHODS)) {
      var nameless = mock(org.bukkit.OfflinePlayer.class);
      bukkit.when(() -> Bukkit.getOfflinePlayer(offline.getUniqueId())).thenReturn(nameless);
      when(escrow.describeQueues()).thenReturn(List.of("captured owner / operation (held)"));
      commands.onCommand(sender, command, "r", new String[] {"escrow", "list"});
      sent.assertSent(sender, MessageType.LIST, "■ captured owner / operation (held)");
      commands.onCommand(sender, command, "r", new String[] {"escrow", "return", "missing"});
    }
    commands.onCommand(sender, command, "r", new String[] {"escrow", "return", "Alice"});
    when(escrow.hasEscrow(player.getUniqueId())).thenReturn(true);
    commands.onCommand(sender, command, "r", new String[] {"escrow", "return", "Alice"});
    when(escrow.hasEscrow(player.getUniqueId())).thenReturn(false);
    when(escrow.hasPending(player.getUniqueId())).thenReturn(true);
    commands.onCommand(sender, command, "r", new String[] {"escrow", "return", "Alice"});
    verify(escrow, times(3)).adminReturn(player);
    commands.onCommand(sender, command, "r", new String[] {"escrow", "return", "missing"});
    player.disconnect();
    commands.onCommand(sender, command, "r", new String[] {"escrow", "return", "Alice"});
    sent.assertSent(sender, MessageType.STAFF, OFFLINE.formatted("Alice"));
  }

  @Test
  void tabCompletionFiltersAtEveryDepth() {
    var c = new CommandManager();
    var sender = mock(CommandSender.class);
    when(sender.hasPermission("recycler.admin")).thenReturn(true);
    server.addPlayer("Alice");
    server.addPlayer("Bob");
    assertEquals(
        List.of("reload", "escrow"), c.onTabComplete(sender, null, "r", new String[] {null}));
    assertEquals(
        List.of("reload", "escrow"), c.onTabComplete(sender, null, "r", new String[] {""}));
    assertEquals(List.of("reload"), c.onTabComplete(sender, null, "r", new String[] {"RE"}));
    assertEquals(
        List.of("list", "return"), c.onTabComplete(sender, null, "r", new String[] {"escrow", ""}));
    assertEquals(
        List.of("Alice"),
        c.onTabComplete(sender, null, "r", new String[] {"escrow", "return", "a"}));
    for (String[] args :
        List.of(
            new String[] {},
            new String[] {"other", "x"},
            new String[] {"other", "return", "x"},
            new String[] {"escrow", "list", "x"},
            new String[] {"escrow", "return", "x", "x"}))
      assertTrue(c.onTabComplete(sender, null, "r", args).isEmpty());
  }

  @Test
  void returnCompletionIncludesRecognizedOfflineQueuesWithoutPerKeystrokeDiscovery() throws Exception {
    var escrow = spy(new EscrowManager());
    when(plugin.getEscrowManager()).thenReturn(escrow);
    var alice = server.addPlayer("Alice");
    var aliceRow = queued(escrow, token(alice).owner(), "pending");
    alice.disconnect();
    var bob = server.addPlayer("Bob");
    queued(escrow, token(bob).owner(), "escrow");
    var held = server.addPlayer("Herbie");
    queued(escrow, token(held).owner(), "held");
    held.disconnect();
    var finished = server.addPlayer("Finished");
    queued(escrow, token(finished).owner(), "delivered");
    finished.disconnect();
    UUID unknownId = UUID.randomUUID();
    queued(escrow, new net.tfminecraft.recycler.ownership.QueueIdentity.Owner(unknownId, UUID.randomUUID()), "pending");
    var sender = mock(CommandSender.class);
    when(sender.hasPermission("recycler.admin")).thenReturn(true);
    var commands = new CommandManager();
    try (var bukkit = mockStatic(Bukkit.class, CALLS_REAL_METHODS);
        var queues = mockStatic(ReturnStore.class, CALLS_REAL_METHODS)) {
      var unknown = mock(OfflinePlayer.class);
      bukkit.when(() -> Bukkit.getOfflinePlayer(unknownId)).thenReturn(unknown);
      escrow.loadPending();
      commands.trackPendingOwners();
      clearInvocations(escrow);
      bukkit.clearInvocations();
      queues.clearInvocations();
      assertEquals(List.of("Alice", "Bob", "Herbie"), commands.onTabComplete(sender, null, "recycler", new String[]{"escrow", "return", ""}));
      assertEquals(List.of("Alice"), commands.onTabComplete(sender, null, "recycler", new String[]{"ESCROW", "RETURN", "aL"}));
      assertEquals(List.of("Bob"), commands.onTabComplete(sender, null, "recycler", new String[]{"escrow", "return", "b"}));
      assertTrue(commands.onTabComplete(sender, null, "recycler", new String[]{"escrow", "return", "Finished"}).isEmpty());
      assertTrue(commands.onTabComplete(sender, null, "recycler", new String[]{"escrow", "return", "missing"}).isEmpty());
      server.getScheduler().performTicks(300);
      assertEquals(List.of("Alice", "Bob", "Herbie"), commands.onTabComplete(sender, null, "recycler", new String[]{"escrow", "return", ""}));
      verify(escrow, never()).listPendingPlayerIds();
      bukkit.verify(() -> Bukkit.getOfflinePlayer(any(UUID.class)), never());
      queues.verify(() -> ReturnStore.read(any(Path.class)), never());
      commands.onCommand(sender, null, "recycler", new String[]{"escrow", "return", "Alice"});
      sent.assertSent(sender, MessageType.STAFF, OFFLINE.formatted("Alice"));
      when(sender.hasPermission("recycler.admin")).thenReturn(false);
      assertTrue(commands.onTabComplete(sender, null, "recycler", new String[]{"escrow", "return", ""}).isEmpty());
      when(sender.hasPermission("recycler.admin")).thenReturn(true);
      escrow.store().update(aliceRow, row -> row.addProperty("state", "delivered"));
      var later = server.addPlayer("LaterOwner");
      queued(escrow, token(later).owner(), "pending");
      later.disconnect();
      assertTrue(commands.onTabComplete(sender, null, "recycler", new String[]{"escrow", "return", "Alice"}).isEmpty());
      assertEquals(List.of("LaterOwner"), commands.onTabComplete(sender, null, "recycler", new String[]{"escrow", "return", "la"}));
      bukkit.clearInvocations();
      queues.clearInvocations();
      server.getScheduler().performTicks(300);
      assertEquals(List.of("Bob", "Herbie", "LaterOwner"), commands.onTabComplete(sender, null, "recycler", new String[]{"escrow", "return", ""}));
      queues.verify(() -> ReturnStore.read(any(Path.class)), never());
      bukkit.verify(() -> Bukkit.getOfflinePlayer(any(UUID.class)), never());
      var mixedCaseBob = mock(OfflinePlayer.class);
      when(mixedCaseBob.getName()).thenReturn("bOb");
      bukkit.when(() -> Bukkit.getOfflinePlayer(bob.getUniqueId())).thenReturn(mixedCaseBob);
      queued(escrow, token(bob).owner(), "held");
      assertEquals(List.of("Bob"), commands.onTabComplete(sender, null, "recycler", new String[]{"escrow", "return", "B"}));
    }
  }

  @Test
  void pendingOwnerRenameOnJoinReplacesOldCompletionThroughLogoutWithoutQueueChanges() throws Exception {
    for (String name : List.of("TLibs", "MMOItems", "MythicLib", "ItemsAdder"))
      MockBukkit.createMockPlugin(name);
    var loaded = MockBukkit.load(Recycler.class);
    var commands = (CommandManager) loaded.getCommand("recycler").getExecutor();
    var escrow = loaded.getEscrowManager();
    var player = server.addPlayer("OldName");
    var owner = token(player).owner();
    for (int slot = 0; slot < 36; slot++)
      player.getInventory().setItem(slot, new org.bukkit.inventory.ItemStack(Material.STONE, 64));
    escrow.putEscrow(player.getUniqueId(), item(Material.DIAMOND));
    escrow.pending(owner);
    player.disconnect();
    var row = escrow.store().rows(owner).getFirst();
    Path file = escrow.store().file(owner, ReturnStore.id(row));
    byte[] before = Files.readAllBytes(file);
    var store = spy(escrow.store());
    var field = EscrowManager.class.getDeclaredField("store");
    field.setAccessible(true); field.set(escrow, store);
    var sender = mock(CommandSender.class);
    when(sender.hasPermission("recycler.admin")).thenReturn(true);
    String[] args = {"escrow", "return", ""};
    assertEquals(List.of("OldName"), commands.onTabComplete(sender, null, "recycler", args));
    player.setName("NewName");
    assertTrue(player.reconnect());
    var whileOnline = commands.onTabComplete(sender, null, "recycler", args);
    player.disconnect();
    var afterLogout = commands.onTabComplete(sender, null, "recycler", args);
    assertEquals("NewName", Bukkit.getOfflinePlayer(player.getUniqueId()).getName());
    commands.onCommand(sender, null, "recycler", new String[]{"escrow", "return", "NewName"});
    sent.assertSent(sender, MessageType.STAFF, OFFLINE.formatted("NewName"));
    assertArrayEquals(before, Files.readAllBytes(file));
    verify(store, never()).allFiles();
    assertAll(
        () -> assertEquals(List.of("NewName"), whileOnline),
        () -> assertEquals(List.of("NewName"), afterLogout),
        () -> assertEquals(List.of("NewName"), commands.onTabComplete(sender, null, "recycler", new String[]{"escrow", "return", "nE"})),
        () -> assertTrue(commands.onTabComplete(sender, null, "recycler", new String[]{"escrow", "return", "oLd"}).isEmpty()));
    clearInvocations(store);
    try (var bukkit = mockStatic(Bukkit.class, CALLS_REAL_METHODS)) {
      for (int i = 0; i < 10; i++)
        assertEquals(List.of("NewName"), commands.onTabComplete(sender, null, "recycler", args));
      server.getScheduler().performTicks(300);
      bukkit.verify(() -> Bukkit.getOfflinePlayer(any(UUID.class)), never());
      verify(store, never()).rows(any());
      verify(store, never()).allFiles();
    }
  }

  @Test
  void joinedRenameSurvivesUnrelatedQueueChangesWithAStaleOfflineProfile() throws Exception {
    for (String name : List.of("TLibs", "MMOItems", "MythicLib", "ItemsAdder"))
      MockBukkit.createMockPlugin(name);
    var loaded = MockBukkit.load(Recycler.class);
    var escrow = loaded.getEscrowManager();
    var commands = (CommandManager) loaded.getCommand("recycler").getExecutor();
    var player = server.addPlayer("OldName");
    var owner = token(player).owner();
    var row = queued(escrow, owner, "held");
    Path file = escrow.store().file(owner, ReturnStore.id(row));
    byte[] before = Files.readAllBytes(file);
    player.disconnect();
    player.setName("NewName");
    assertTrue(player.reconnect());
    player.disconnect();
    var sender = mock(CommandSender.class);
    when(sender.hasPermission("recycler.admin")).thenReturn(true);
    String[] args = {"escrow", "return", ""};
    assertEquals(List.of("NewName"), commands.onTabComplete(sender, null, "recycler", args));
    try (var bukkit = mockStatic(Bukkit.class, CALLS_REAL_METHODS)) {
      var stale = mock(OfflinePlayer.class);
      when(stale.getName()).thenReturn("OldName");
      bukkit.when(() -> Bukkit.getOfflinePlayer(owner.account())).thenReturn(stale);
      var unrelated = new net.tfminecraft.recycler.ownership.QueueIdentity.Owner(UUID.randomUUID(), UUID.randomUUID());
      bukkit.when(() -> Bukkit.getOfflinePlayer(unrelated.account())).thenReturn(mock(OfflinePlayer.class));
      var otherRow = queued(escrow, unrelated, "held");
      assertEquals(List.of("NewName"), commands.onTabComplete(sender, null, "recycler", args));
      escrow.store().update(otherRow, copy -> copy.addProperty("state", "delivered"));
      assertEquals(List.of("NewName"), commands.onTabComplete(sender, null, "recycler", new String[]{"escrow", "return", "nE"}));
      assertTrue(commands.onTabComplete(sender, null, "recycler", new String[]{"escrow", "return", "oLd"}).isEmpty());
      assertArrayEquals(before, Files.readAllBytes(file));
      bukkit.verify(() -> Bukkit.getOfflinePlayer(owner.account()), never());
      escrow.store().update(row, copy -> copy.addProperty("state", "delivered"));
      assertTrue(commands.onTabComplete(sender, null, "recycler", args).isEmpty());
    }
  }

  @Test
  void joiningAnUnnamedPendingOwnerCachesTheJoinedNameWithoutCachingOtherPlayers() throws Exception {
    for (String name : List.of("TLibs", "MMOItems", "MythicLib", "ItemsAdder"))
      MockBukkit.createMockPlugin(name);
    var loaded = MockBukkit.load(Recycler.class);
    var escrow = loaded.getEscrowManager();
    var commands = (CommandManager) loaded.getCommand("recycler").getExecutor();
    var sender = mock(CommandSender.class);
    when(sender.hasPermission("recycler.admin")).thenReturn(true);
    UUID account = UUID.randomUUID();
    var owner = new net.tfminecraft.recycler.ownership.QueueIdentity.Owner(account, UUID.randomUUID());
    String[] args = {"escrow", "return", ""};
    try (var bukkit = mockStatic(Bukkit.class, CALLS_REAL_METHODS)) {
      var unnamed = mock(OfflinePlayer.class);
      bukkit.when(() -> Bukkit.getOfflinePlayer(account)).thenReturn(unnamed);
      queued(escrow, owner, "held");
      assertTrue(commands.onTabComplete(sender, null, "recycler", args).isEmpty());
      bukkit.clearInvocations();
      var joined = new org.mockbukkit.mockbukkit.entity.PlayerMock(server, "JoinedName", account);
      server.addPlayer(joined);
      assertEquals(List.of("JoinedName"), commands.onTabComplete(sender, null, "recycler", args));
      joined.disconnect();
      assertEquals(List.of("JoinedName"), commands.onTabComplete(sender, null, "recycler", args));
      var other = server.addPlayer("OtherOnline");
      assertEquals(List.of("JoinedName", "OtherOnline"), commands.onTabComplete(sender, null, "recycler", args));
      other.disconnect();
      assertEquals(List.of("JoinedName"), commands.onTabComplete(sender, null, "recycler", args));
      var unrelated = new net.tfminecraft.recycler.ownership.QueueIdentity.Owner(UUID.randomUUID(), UUID.randomUUID());
      bukkit.when(() -> Bukkit.getOfflinePlayer(unrelated.account())).thenReturn(mock(OfflinePlayer.class));
      var unrelatedRow = queued(escrow, unrelated, "pending");
      assertEquals(List.of("JoinedName"), commands.onTabComplete(sender, null, "recycler", args));
      escrow.store().update(unrelatedRow, copy -> copy.addProperty("state", "consumed"));
      assertEquals(List.of("JoinedName"), commands.onTabComplete(sender, null, "recycler", new String[]{"escrow", "return", "jO"}));
      bukkit.verify(() -> Bukkit.getOfflinePlayer(account), never());
      escrow.store().update(escrow.store().rows(owner).getFirst(), copy -> copy.addProperty("state", "delivered"));
      assertTrue(commands.onTabComplete(sender, null, "recycler", args).isEmpty());
      queued(escrow, owner, "held");
      assertTrue(commands.onTabComplete(sender, null, "recycler", args).isEmpty());
      bukkit.verify(() -> Bukkit.getOfflinePlayer(account));
    }
  }

  @Test
  void offlineCompletionFollowsEstateSourceRemovalAndRecipientTerminalization() throws Exception {
    var escrow = new EscrowManager();
    when(plugin.getEscrowManager()).thenReturn(escrow);
    var source = server.addPlayer("PreviousOwner");
    var from = token(source).owner();
    queued(escrow, from, "pending");
    source.disconnect();
    var recipient = server.addPlayer("RecipientOwner");
    var to = token(recipient).owner();
    recipient.disconnect();
    var commands = new CommandManager();
    commands.trackPendingOwners();
    var sender = mock(CommandSender.class);
    when(sender.hasPermission("recycler.admin")).thenReturn(true);
    String[] args = {"escrow", "return", ""};
    assertEquals(List.of("PreviousOwner"), commands.onTabComplete(sender, null, "recycler", args));
    UUID death = UUID.randomUUID();
    var frozen = net.tfminecraft.tlibs.character.estate.Recipient.FROZEN;
    var decision = new net.tfminecraft.tlibs.character.estate.EstateDecision(death,
        new net.tfminecraft.tlibs.character.CharacterRef(from.account(), from.character()), Optional.empty(), java.time.Instant.EPOCH,
        Optional.empty(), Optional.empty(), Optional.empty(), frozen,
        net.tfminecraft.tlibs.character.estate.Recipient.character(new net.tfminecraft.tlibs.character.CharacterRef(to.account(), to.character())),
        frozen, net.tfminecraft.tlibs.character.estate.Recipient.SENDER, 1);
    escrow.store().transfer(death, decision.toString(), from, to, () -> true);
    assertEquals(List.of("RecipientOwner"), commands.onTabComplete(sender, null, "recycler", args));
    escrow.store().update(escrow.store().rows(to).getFirst(), row -> row.addProperty("state", "delivered"));
    assertTrue(commands.onTabComplete(sender, null, "recycler", args).isEmpty());
  }

  @Test
  void unavailableOfflineNameCannotInterruptDurableQueueChanges() throws Exception {
    var escrow = new EscrowManager();
    when(plugin.getEscrowManager()).thenReturn(escrow);
    var commands = new CommandManager();
    commands.trackPendingOwners();
    UUID unavailable = UUID.randomUUID();
    var owner = new net.tfminecraft.recycler.ownership.QueueIdentity.Owner(unavailable, UUID.randomUUID());
    try (var bukkit = mockStatic(Bukkit.class, CALLS_REAL_METHODS)) {
      bukkit.when(() -> Bukkit.getOfflinePlayer(unavailable)).thenThrow(new IllegalStateException("profile unavailable"));
      var row = queued(escrow, owner, "pending");
      assertEquals(List.of(unavailable), escrow.listPendingPlayerIds());
      assertEquals(row, ReturnStore.read(escrow.store().file(owner, ReturnStore.id(row))));
      var sender = mock(CommandSender.class);
      when(sender.hasPermission("recycler.admin")).thenReturn(true);
      assertTrue(commands.onTabComplete(sender, null, "recycler", new String[]{"escrow", "return", ""}).isEmpty());
      var known = mock(OfflinePlayer.class);
      when(known.getName()).thenReturn("KnownOwner");
      bukkit.when(() -> Bukkit.getOfflinePlayer(unavailable)).thenReturn(known);
      escrow.store().update(row, copy -> copy.addProperty("state", "consumed"));
      queued(escrow, owner, "held");
      assertEquals(List.of("KnownOwner"), commands.onTabComplete(sender, null, "recycler", new String[]{"escrow", "return", "kN"}));
    }
  }

  private com.google.gson.JsonObject queued(EscrowManager escrow, net.tfminecraft.recycler.ownership.QueueIdentity.Owner owner, String state) throws IOException {
    var payload = new com.google.gson.JsonObject();
    payload.addProperty("state", state);
    return escrow.store().create(owner, UUID.randomUUID(), payload);
  }

  @Test
  void realPluginLifecycleCreatesResourcesRegistersManagersAndReloads() throws Exception {
    for (String name : List.of("TLibs", "MMOItems", "MythicLib", "ItemsAdder"))
      MockBukkit.createMockPlugin(name);
    Recycler loaded = MockBukkit.load(Recycler.class);
    assertSame(loaded, Recycler.plugin);
    assertNotNull(loaded.getEscrowManager());
    assertNotNull(loaded.getInventoryManager());
    assertNotNull(loaded.getRecyclerManager());
    assertNotNull(loaded.getProviderChain());
    assertInstanceOf(CommandManager.class, loaded.getCommand("recycler").getExecutor());
    assertTrue(Arrays.stream(org.bukkit.event.player.PlayerJoinEvent.getHandlerList().getRegisteredListeners())
        .anyMatch(listener -> listener.getPlugin() == loaded && listener.getListener() == loaded.getCommand("recycler").getExecutor()));
    Path live = loaded.getDataFolder().toPath().resolve("messages.yml");
    assertTrue(Files.readString(live).lines().allMatch(line -> line.startsWith("#")), "The server file only holds its own changes");
    Files.writeString(live, "station:\n  recycled: '&aDone'\n");
    assertTrue(loaded.reloadAll());
    assertEquals("Done", loaded.getMessages().get("station.recycled", MessageType.SUCCESS).plain());
    server.getScheduler().performTicks(2);
    var store = spy(loaded.getEscrowManager().store());
    var field = EscrowManager.class.getDeclaredField("store");
    field.setAccessible(true); field.set(loaded.getEscrowManager(), store);
    server.getScheduler().performTicks(300);
    verify(store, never()).allFiles();
    loaded.onEnable();
    Files.writeString(loaded.getDataFolder().toPath().resolve("config.yml"), "bad: [");
    assertFalse(loaded.reloadAll());
    loaded.onEnable();
    loaded.onDisable();
  }

  @Test
  void lifecycleReportsMissingCommandResourcesAndCopyFailures() throws Exception {
    for (String name : List.of("TLibs", "MMOItems", "MythicLib", "ItemsAdder"))
      MockBukkit.createMockPlugin(name);
    var real = spy(MockBukkit.load(Recycler.class));
    doReturn(dir.resolve("new-plugin").toFile()).when(real).getDataFolder();
    doReturn(server).when(real).getServer();
    doReturn(java.util.logging.Logger.getAnonymousLogger()).when(real).getLogger();
    doReturn(null).when(real).getCommand("recycler");
    doReturn(null).when(real).getResource(anyString());
    real.onEnable();
    assertSame(real, Recycler.plugin);
    doReturn(
            new ByteArrayInputStream("x".getBytes()) {
              public int read(byte[] b, int off, int len) {
                throw new java.io.UncheckedIOException(new IOException("broken"));
              }
            })
        .when(real)
        .getResource("failed");
    // A directory target forces the real Files.copy failure without weakening production guards.
    doReturn(new ByteArrayInputStream("x".getBytes())).when(real).getResource("blocked/file.yml");
    Files.writeString(dir.resolve("new-plugin/blocked"), "file");
    invoke(real, "copyResourceIfMissing", new Class[] {String.class}, "blocked/file.yml");
    real.onDisable();
  }

  @Test
  void bundledResourceCopyClosesFailingStreams() throws Exception {
    for (String name : List.of("TLibs", "MMOItems", "MythicLib", "ItemsAdder"))
      MockBukkit.createMockPlugin(name);
    var loaded = spy(MockBukkit.load(Recycler.class));
    doReturn(dir.toFile()).when(loaded).getDataFolder();
    doReturn(
            new ByteArrayInputStream("x".getBytes()) {
              public void close() throws IOException {
                throw new IOException("close failure");
              }
            })
        .when(loaded)
        .getResource("close.yml");
    invoke(loaded, "copyResourceIfMissing", new Class[] {String.class}, "close.yml");
    assertEquals("x", Files.readString(dir.resolve("close.yml")));
  }

  @Test
  void copyReadAndCloseErrorsAreBothHandled() throws Exception {
    for (String name : List.of("TLibs", "MMOItems", "MythicLib", "ItemsAdder"))
      MockBukkit.createMockPlugin(name);
    var loaded = spy(MockBukkit.load(Recycler.class));
    doReturn(dir.toFile()).when(loaded).getDataFolder();
    var stream = mock(InputStream.class);
    when(stream.read(any(byte[].class), anyInt(), anyInt())).thenThrow(new IOException("read"));
    doThrow(new IOException("close")).when(stream).close();
    doReturn(stream).when(loaded).getResource("read.yml");
    invoke(loaded, "copyResourceIfMissing", new Class[] {String.class}, "read.yml");
  }
  @Test void optionalUnavailableIdentityAndMigrationFailureStayScheduledAndHeld() throws Exception {
    for(String name:List.of("TLibs","MMOItems","MythicLib","ItemsAdder"))MockBukkit.createMockPlugin(name);
    var loaded=MockBukkit.load(Recycler.class);var escrow=loaded.getEscrowManager();
    var identity=mock(net.tfminecraft.recycler.ownership.QueueIdentity.class);var field=EscrowManager.class.getDeclaredField("identity");field.setAccessible(true);field.set(escrow,identity);
    var store=mock(net.tfminecraft.recycler.ownership.ReturnStore.class);field=EscrowManager.class.getDeclaredField("store");field.setAccessible(true);field.set(escrow,store);
    doThrow(new IOException("migration blocked")).when(store).migrate(identity);
    loaded.onEnable();server.getScheduler().performTicks(2);verify(store,atLeast(2)).migrate(identity);
  }
}
