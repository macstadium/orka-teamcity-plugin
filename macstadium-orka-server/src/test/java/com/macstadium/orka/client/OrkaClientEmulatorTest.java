package com.macstadium.orka.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.endsWith;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;

import org.mockito.ArgumentCaptor;
import org.testng.annotations.Test;

@Test
public class OrkaClientEmulatorTest {
    private static final String ROUTER_404 = "404 page not found";

    public void when_getting_emulator_configs_should_read_them_from_orka_default() throws IOException {
        OrkaClient client = spy(new OrkaClient("http://orka", "token"));
        doReturn(new HttpResponse("{\"items\":[{\"name\":\"pixel\",\"platform\":\"android-36\","
                + "\"imageType\":\"google_apis\"},{\"name\":\"tablet\"}]}", 200, true)).when(client).get(anyString());

        EmulatorConfigResponse response = client.getEmulatorConfigs();

        verify(client).get("http://orka/api/v1/namespaces/orka-default/emulatorconfigs/android");
        assertTrue(response.isSuccessful());
        assertEquals(2, response.getConfigs().size());
        assertEquals("pixel", response.getConfigs().get(0).getName());
        assertEquals("google_apis", response.getConfigs().get(0).getImageType());
    }

    public void when_cluster_has_no_emulator_routes_should_say_which_orka_version_is_needed() throws IOException {
        OrkaClient client = spy(new OrkaClient("http://orka", "token"));
        doReturn(new HttpResponse(ROUTER_404, 404, false)).when(client).get(anyString());
        doReturn(new HttpResponse(ROUTER_404, 404, false)).when(client).post(anyString(), anyString());

        assertEquals(OrkaClient.EMULATORS_UNSUPPORTED, client.getEmulatorConfigs().getMessage());
        assertEquals(OrkaClient.EMULATORS_UNSUPPORTED, client.getEmulators("ns").getMessage());
        EmulatorResponse deploy = client.deployEmulator("ns", "vm", "pixel", "vm-emu-1", 10);
        assertEquals(OrkaClient.EMULATORS_UNSUPPORTED, deploy.getMessage());
        assertFalse(deploy.isSuccessful());
    }

    public void when_api_answers_404_with_json_should_keep_its_message() throws IOException {
        OrkaClient client = spy(new OrkaClient("http://orka", "token"));
        doReturn(new HttpResponse("{\"message\":\"emulator config pixel not found\"}", 404, false)).when(client)
                .post(anyString(), anyString());

        EmulatorResponse response = client.deployEmulator("ns", "vm", "pixel", "vm-emu-1", 10);

        assertFalse(response.isSuccessful());
        assertEquals("emulator config pixel not found", response.getMessage());
    }

    public void when_deploying_emulator_should_post_the_pairing_and_read_the_relay() throws IOException {
        OrkaClient client = spy(new OrkaClient("http://orka", "token"));
        doReturn(new HttpResponse("{\"name\":\"vm-emu-1\",\"vmName\":\"vm\",\"status\":\"Running\","
                + "\"relayIP\":\"192.168.64.1\",\"relayPort\":5555}", 200, true)).when(client)
                        .post(anyString(), anyString());

        EmulatorResponse response = client.deployEmulator("ns", "vm", "pixel", "vm-emu-1", 7);

        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(client).post(endsWith("/api/v1/namespaces/ns/emulators/android"), body.capture());
        JsonObject request = new JsonParser().parse(body.getValue()).getAsJsonObject();
        assertEquals("vm", request.get("vmName").getAsString());
        assertEquals("pixel", request.get("config").getAsString());
        assertEquals("vm-emu-1", request.get("name").getAsString());
        assertEquals(7, request.get("timeout").getAsInt());

        assertTrue(response.hasRelay());
        assertEquals("192.168.64.1", response.getRelayIP());
        assertEquals(5555, response.getRelayPort());
    }

    public void when_listing_emulators_should_read_items() throws IOException {
        OrkaClient client = spy(new OrkaClient("http://orka", "token"));
        doReturn(new HttpResponse("{\"items\":[{\"name\":\"vm-emu-1\",\"vmName\":\"vm\",\"relayIP\":\"10.0.0.1\","
                + "\"relayPort\":5555},{\"name\":\"other-emu-1\",\"vmName\":\"other\"}]}", 200, true)).when(client)
                        .get(anyString());

        EmulatorListResponse response = client.getEmulators("ns");

        verify(client).get("http://orka/api/v1/namespaces/ns/emulators/android");
        assertEquals(2, response.getEmulators().size());
        assertEquals("vm", response.getEmulators().get(0).getVMName());
        assertFalse(response.getEmulators().get(1).hasRelay());
    }
}
