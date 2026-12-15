package com.macstadium.orka.web;

import com.intellij.openapi.diagnostic.Logger;
import com.macstadium.orka.client.EmulatorConfigResponse;
import com.macstadium.orka.client.OrkaClient;

import java.io.IOException;
import java.util.Map;

import jetbrains.buildServer.serverSide.crypt.RSACipher;

import org.jdom.Element;

/**
 * Lists the cluster's Android emulator configs for the profile form. A cluster that cannot list them gets an
 * element with an error attribute instead, so the form can say why the list is empty.
 */
public class EmulatorConfigHandler implements RequestHandler {
    private static final Logger LOG = Logger.getInstance(EmulatorConfigHandler.class.getName());
    private static final String ORKA_ENDPOINT = "orkaEndpoint";
    private static final String ORKA_TOKEN = "token";
    static final String LOOKUP_FAILED = "Could not read the cluster's emulator configs";

    public Element handle(Map<String, String> params) {
        String endpoint = params.get(ORKA_ENDPOINT);
        String token = RSACipher.decryptWebRequestData(params.get(ORKA_TOKEN));

        try {
            return toElement(this.createClient(endpoint, token).getEmulatorConfigs());
        } catch (IOException | RuntimeException e) {
            LOG.debug("Get emulator configs error", e);
            return new Element("emulatorConfigs").setAttribute("error", LOOKUP_FAILED);
        }
    }

    OrkaClient createClient(String endpoint, String token) throws IOException {
        return new OrkaClient(endpoint, token);
    }

    static Element toElement(EmulatorConfigResponse response) {
        Element result = new Element("emulatorConfigs");
        if (!response.isSuccessful()) {
            String message = response.getMessage();
            return result.setAttribute("error", message != null && !message.isEmpty() ? message : LOOKUP_FAILED);
        }
        response.getConfigs()
                .forEach(config -> result.addContent(new Element("emulatorConfig").addContent(config.getName())));
        return result;
    }
}
