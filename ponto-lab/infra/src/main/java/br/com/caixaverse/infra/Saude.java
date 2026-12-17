package br.com.caixaverse.infra;

import jakarta.ws.rs.*;
import java.util.Map;

@Path("/saude")
public class Saude {
    @GET @Produces("application/json")
    public Map<String, String> estado() { return Map.of("status", "OK"); }
}
