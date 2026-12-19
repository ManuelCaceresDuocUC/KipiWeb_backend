package com.posbarlacteo.PosBarLacteo.controller;

import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.posbarlacteo.PosBarLacteo.security.SecurityUtils;
import com.posbarlacteo.PosBarLacteo.service.MontoLibreService;

/** Avisos al administrador por códigos escaneados en caja que no están registrados (solo ADMIN, ver SecurityConfig). */
@RestController
@RequestMapping("/api/avisos-productos")
public class AvisoProductoController {

    private final MontoLibreService servicio;

    public AvisoProductoController(MontoLibreService servicio) {
        this.servicio = servicio;
    }

    @GetMapping
    public List<Map<String, Object>> pendientes() {
        return servicio.pendientes(SecurityUtils.actual());
    }

    @PostMapping("/{id}/descartar")
    public Map<String, Object> descartar(@PathVariable Long id) {
        servicio.descartar(SecurityUtils.actual(), id);
        return Map.of("ok", true);
    }
}
