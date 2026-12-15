package com.macstadium.orka.web;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.macstadium.orka.client.EmulatorConfigResponse;
import com.macstadium.orka.client.HttpResponse;
import com.macstadium.orka.client.OrkaClient;
import com.macstadium.orka.client.OrkaEmulatorConfig;

import java.util.Arrays;

import org.jdom.Element;
import org.testng.annotations.Test;

@Test
public class EmulatorConfigHandlerTest {
    public void when_cluster_lists_configs_should_return_their_names() {
        EmulatorConfigResponse response = new EmulatorConfigResponse(Arrays.asList(
                new OrkaEmulatorConfig("pixel", "android-36", "google_apis", null),
                new OrkaEmulatorConfig("tablet", "android-35", "google_apis", "pixel_tablet")), null);
        response.setHttpResponse(new HttpResponse("", 200, true));

        Element result = EmulatorConfigHandler.toElement(response);

        assertNull(result.getAttributeValue("error"));
        assertEquals(2, result.getChildren("emulatorConfig").size());
        assertEquals("pixel", ((Element) result.getChildren("emulatorConfig").get(0)).getText());
    }

    public void when_cluster_does_not_support_emulators_should_return_the_reason() {
        EmulatorConfigResponse response = new EmulatorConfigResponse(null, OrkaClient.EMULATORS_UNSUPPORTED);
        response.setHttpResponse(new HttpResponse("404 page not found", 404, false));

        Element result = EmulatorConfigHandler.toElement(response);

        assertEquals(OrkaClient.EMULATORS_UNSUPPORTED, result.getAttributeValue("error"));
        assertEquals(0, result.getChildren("emulatorConfig").size());
    }

    public void when_lookup_fails_without_a_message_should_return_a_generic_reason() {
        EmulatorConfigResponse response = new EmulatorConfigResponse(null, null);
        response.setHttpResponse(new HttpResponse("", 500, false));

        assertEquals(EmulatorConfigHandler.LOOKUP_FAILED,
                EmulatorConfigHandler.toElement(response).getAttributeValue("error"));
    }
}
