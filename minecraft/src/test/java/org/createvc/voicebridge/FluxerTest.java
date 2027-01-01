package org.createvc.voicebridge;

import com.google.gson.*;
import java.net.http.WebSocket;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FluxerTest {
    @Test void liveKitOriginKeepsProxyPathAndRequiresTls() {
        assertEquals("wss://example.org:8443/livekit",FluxerGateway.mediaUrl("https://example.org:8443/livekit"));
        assertEquals("wss://example.org/socket",FluxerGateway.mediaUrl("wss://example.org/socket"));
        assertThrows(IllegalArgumentException.class, () -> FluxerGateway.mediaUrl("http://example.org/livekit"));
        assertThrows(IllegalArgumentException.class, () -> FluxerGateway.mediaUrl("https://user@example.org/livekit"));
    }
    @Test void selfHostedInviteUsesValidatedApplicationOnly() throws Exception {
        var endpoints = FluxerConfig.Endpoints.explicit("https://chat.test/proxy/api","wss://chat.test/gateway");
        String url = FluxerBotSetup.invite(endpoints,"{\"id\":\"123\",\"name\":\"private\"}","456");
        assertEquals("https://chat.test/proxy/api/v1/oauth2/authorize?response_type=code&client_id=123&scope=bot&permissions=372245520&guild_id=456",url);
        assertThrows(java.io.IOException.class, () -> FluxerBotSetup.invite(endpoints,"{\"id\":\"123&other\"}",""));
        assertThrows(java.io.IOException.class, () -> FluxerBotSetup.invite(endpoints,"{\"id\":\"123\",\"bot_require_code_grant\":true}",""));
    }

    @Test void botEditsProtectOtherProvidersAndRejectStaleValidation(@TempDir Path dir) throws Exception {
        var path = dir.resolve(BridgeConfig.FILE);
        DiscordTokenConfig.addBotToken(path,"discord");
        var initial = FluxerConfig.load(path);
        var cfg = FluxerConfig.edit(path,c -> {
            c.instance = "https://chat.test";
            c.guildId = "123";
            c.categoryId = "456";
        });
        assertThrows(IllegalStateException.class, () -> FluxerConfig.add(path,initial,"wrong-instance"));
        assertEquals(1,FluxerConfig.add(path,cfg,"one"));
        assertEquals(2,FluxerConfig.add(path,cfg,"two"));
        FluxerConfig.edit(path,c -> c.enabled = true);
        String saved = java.nio.file.Files.readString(path);
        assertThrows(java.io.IOException.class, () -> FluxerConfig.add(path,cfg,"one"));
        assertThrows(java.io.IOException.class, () -> FluxerConfig.edit(path,c -> c.maxIdentities = 0));
        assertEquals(saved,java.nio.file.Files.readString(path));
        assertEquals(List.of("two"),FluxerConfig.remove(path,1).botTokens);
        assertFalse(FluxerConfig.remove(path,1).enabled);
        assertEquals(List.of("discord"),DiscordTokenConfig.load(path).botTokens);
    }

    @Test void storedFluxerSlotsCanExceedActiveLimit(@TempDir Path dir) throws Exception {
        var path = dir.resolve(BridgeConfig.FILE);
        var cfg = FluxerConfig.edit(path, c -> c.botTokens = java.util.stream.IntStream.range(0, 31)
                .mapToObj(i -> "test-" + i).toList());
        assertEquals(32, FluxerConfig.add(path, cfg, "extra"));
        assertEquals(20, FluxerConfig.load(path).maxIdentities);
        FluxerConfig.edit(path, c -> c.maxIdentities = 32);
        assertEquals(32, FluxerConfig.load(path).maxIdentities);
        assertEquals("extra", FluxerConfig.remove(path, 31).botTokens.getLast());
    }

    @Test void privateRoleEditsAreScopedAndRejectEveryoneEvenBeforeEnabling(@TempDir Path dir) throws Exception {
        var path = dir.resolve(BridgeConfig.FILE);
        DiscordTokenConfig.editPrivateRole(path, "add", "123456789012345678");
        FluxerConfig.edit(path, cfg -> cfg.guildId = "123");
        for (String invalid : List.of("123", "0", "not-an-id"))
            assertThrows(IllegalArgumentException.class, () ->
                    FluxerConfig.edit(path, cfg -> cfg.editPrivateRole("add", invalid)));
        for (String id : List.of("456", "789", "456"))
            FluxerConfig.edit(path, cfg -> cfg.editPrivateRole("add", id));
        assertEquals(List.of("456", "789"), FluxerConfig.load(path).privateGroupRoleIds);
        FluxerConfig.edit(path, cfg -> cfg.editPrivateRole("remove", "456"));
        assertEquals(List.of("789"), FluxerConfig.load(path).privateGroupRoleIds);
        FluxerConfig.edit(path, cfg -> cfg.editPrivateRole("clear", null));
        assertTrue(FluxerConfig.load(path).privateGroupRoleIds.isEmpty());
        assertEquals(List.of("123456789012345678"), DiscordTokenConfig.load(path).privateGroupRoleIds);
    }

    @Test void discoveryAndCustomPaths() {
        var manifest = JsonParser.parseString("""
            {"endpoints":{"api":"https://internal/api","api_public":"https://site.test:8443/proxy/api/",
            "gateway":"wss://site.test/socket"},"features":{"voice_enabled":true}}
            """).getAsJsonObject();
        var endpoints = FluxerConfig.Endpoints.discover(manifest);
        assertEquals("https://site.test:8443/proxy/api/v1", endpoints.api());
        assertEquals("wss://site.test/socket?v=1&encoding=json", endpoints.gateway().toString());
        manifest.getAsJsonObject("features").addProperty("voice_enabled",false);
        assertThrows(IllegalArgumentException.class, () -> FluxerConfig.Endpoints.discover(manifest));
        assertThrows(IllegalArgumentException.class, () -> FluxerConfig.Endpoints.explicit("https://site.test/api","ws://site.test"));
    }

    @Test void mappingsCannotFollowEndpointChanges(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("config.json");
        var cfg = FluxerConfig.load(file);
        assertFalse(cfg.enabled);
        cfg.enabled = true;
        cfg.guildId = "1";
        cfg.categoryId = "2";
        cfg.botTokens = List.of("fixture");
        cfg.apiUrl = "https://host.test/api/v1";
        cfg.gatewayUrl = "wss://host.test/socket";
        cfg.save(file);
        cfg = FluxerConfig.load(file);
        cfg.channelMappings.put(UUID.randomUUID(),"3");
        cfg.save(file);
        assertEquals(cfg.channelMappings, FluxerConfig.load(file).channelMappings);
        cfg.apiUrl = "https://other.test/api";
        cfg.save(file);
        assertThrows(java.io.IOException.class, () -> FluxerConfig.load(file));
    }

    @Test void protectedChannelExcludesParentGrants() {
        var cfg = new FluxerConfig();
        cfg.guildId = "1";
        cfg.privateGroupRoleIds = List.of("4");
        var category = JsonParser.parseString("""
            {"guild_id":"1","type":4,"permission_overwrites":[{"id":"2","type":0,"allow":"1024","deny":"0"}]}
            """).getAsJsonObject();
        var group = new VoicechatIntegration.GroupInfo(UUID.randomUUID(),"Private",true,false,false,"NORMAL");
        var rules = FluxerBridge.channelBody(cfg,group,category,Set.of("3")).getAsJsonArray("permission_overwrites");
        Map<String, JsonObject> ids = new HashMap<>();
        rules.forEach(r -> ids.put(r.getAsJsonObject().get("id").getAsString(),r.getAsJsonObject()));
        assertEquals(Set.of("1","3","4"),ids.keySet());
        var personal = new VoicechatIntegration.GroupInfo(UUID.randomUUID(),"Personal",true,true,false,"PERSONAL","5");
        var privateRules = FluxerBridge.channelBody(cfg,personal,category,Set.of("3","5")).getAsJsonArray("permission_overwrites");
        Set<String> personalAccess = new HashSet<>();
        privateRules.forEach(r -> personalAccess.add(r.getAsJsonObject().get("id").getAsString()));
        assertEquals(Set.of("1","3","5"), personalAccess);
        assertEquals(1049600,ids.get("1").get("deny").getAsLong());
        assertEquals(1,ids.get("3").get("type").getAsInt());
        assertEquals(0,ids.get("4").get("type").getAsInt());
    }

    @Test void gatewayMatchesGrantsAndClosesStaleJoin() throws Exception {
        var sent = new ArrayList<JsonObject>();
        var ws = (WebSocket) Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{WebSocket.class},
                (proxy,method,args) -> {
                    if (!method.getName().equals("sendText")) return null;
                    sent.add(JsonParser.parseString(args[0].toString()).getAsJsonObject());
                    return CompletableFuture.completedFuture(proxy);
                });
        var joining = new CompletableFuture<String>();
        var release = new CompletableFuture<Long>();
        var closed = new CompletableFuture<Long>();
        var media = new FluxerGateway.Voice() {
            public long FluxJoin(String url,String token,String key,int receive) {
                joining.complete(url + ":" + token + ":" + receive);
                return release.join();
            }
            public void FluxSend(long h,byte[] b,int n) {}
            public int FluxRead(long h,byte[] b,int n) { return 0; }
            public void FluxClose(long h) { closed.complete(h); }
        };
        try (var timer = Executors.newSingleThreadScheduledExecutor();
             var gateway = new FluxerGateway("fixture","1",media,timer,m -> {})) {
            gateway.onOpen(ws);
            gateway.onText(ws,"{\"op\":10,\"d\":",false);
            gateway.onText(ws,"{\"heartbeat_interval\":30000}}",true);
            assertEquals(2,sent.getFirst().get("op").getAsInt());
            gateway.onText(ws,"{\"op\":0,\"t\":\"READY\",\"d\":{\"user\":{\"id\":\"2\"}}}",true);
            gateway.assign("3",true);
            assertEquals(4,sent.getLast().get("op").getAsInt());
            String grant = """
                {"op":0,"t":"VOICE_SERVER_UPDATE","d":{"guild_id":"1","channel_id":"3",
                "endpoint":"https://voice.test/livekit","token":"grant","connection_id":"abc"}}
                """;
            gateway.onText(ws,grant.replace("\"3\"","\"4\""),true);
            gateway.onText(ws,grant,true);
            assertEquals("wss://voice.test/livekit:grant:1",joining.get(3,TimeUnit.SECONDS));
            gateway.assign(null,false);
            release.complete(42L);
            assertEquals(42L,closed.get(3,TimeUnit.SECONDS));
            assertEquals(0,gateway.handle);
        }
    }

    @Test void nativeBinding() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue("Linux".equals(System.getProperty("os.name"))
                && "amd64".equals(System.getProperty("os.arch")));
        assertEquals(-1,FluxerGateway.Voice.load().FluxRead(0,new byte[8],8));
    }
}
