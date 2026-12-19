package com.posbarlacteo.PosBarLacteo.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.posbarlacteo.PosBarLacteo.exception.RecursoNoEncontradoException;
import com.posbarlacteo.PosBarLacteo.model.AvisoProducto;
import com.posbarlacteo.PosBarLacteo.model.Producto;
import com.posbarlacteo.PosBarLacteo.repository.AvisoProductoRepository;
import com.posbarlacteo.PosBarLacteo.repository.EmpresaRepository;
import com.posbarlacteo.PosBarLacteo.repository.ProductoRepository;
import com.posbarlacteo.PosBarLacteo.security.AuthPrincipal;

/**
 * Venta de "solo monto": cuando en caja se escanea un código que la empresa no tiene, el cajero cobra el monto y el
 * administrador recibe un aviso para registrar el producto. Cada empresa tiene un producto interno
 * ("Venta sin registrar") que no controla stock y cuyo precio lo fija el cajero en cada venta.
 */
@Service
public class MontoLibreService {

    public static final String CODIGO_INTERNO = "MONTO-LIBRE";

    private final ProductoRepository productos;
    private final EmpresaRepository empresas;
    private final AvisoProductoRepository avisos;
    private final CatalogoService catalogo;

    public MontoLibreService(ProductoRepository productos, EmpresaRepository empresas,
                             AvisoProductoRepository avisos, CatalogoService catalogo) {
        this.productos = productos;
        this.empresas = empresas;
        this.avisos = avisos;
        this.catalogo = catalogo;
    }

    /** Id del producto interno de la empresa; lo crea la primera vez. */
    @Transactional
    public Long productoId(Long empresaId) {
        return productos.findByCodigoBarrasAndEmpresaId(CODIGO_INTERNO, empresaId)
                .map(Producto::getId)
                .orElseGet(() -> {
                    Producto p = new Producto();
                    p.setEmpresa(empresas.findById(empresaId)
                            .orElseThrow(() -> new RecursoNoEncontradoException("Empresa no encontrada.")));
                    p.setCodigoBarras(CODIGO_INTERNO);
                    p.setDescripcion("Venta sin registrar");
                    p.setPrecio(1.0);
                    p.setUnidadMedida("UN");
                    p.setEsInsumo(false);
                    p.setActivo(true);
                    p.setMontoLibre(true);
                    return productos.save(p).getId();
                });
    }

    /** Avisos pendientes; los que ya tienen producto creado con ese código se cierran solos. */
    @Transactional
    public List<Map<String, Object>> pendientes(AuthPrincipal p) {
        List<AvisoProducto> lista = avisos.findByEmpresaIdAndEstadoOrderByCreadoEnDesc(p.empresaId(), AvisoProducto.PENDIENTE);
        List<Map<String, Object>> salida = new ArrayList<>();
        for (AvisoProducto a : lista) {
            if (productos.findByCodigoBarrasAndEmpresaId(a.getCodigoBarras(), p.empresaId()).isPresent()) {
                a.setEstado(AvisoProducto.RESUELTO);
                a.setCerradoEn(java.time.LocalDateTime.now());
                avisos.save(a);
                continue;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", a.getId());
            m.put("codigo", a.getCodigoBarras());
            m.put("monto", a.getMonto());
            m.put("cajero", a.getCajero());
            m.put("ventaId", a.getVentaId());
            m.put("creadoEn", a.getCreadoEn());
            m.put("sugerencia", catalogo.descripcionLocal(a.getCodigoBarras()));
            salida.add(m);
        }
        return salida;
    }

    @Transactional
    public void descartar(AuthPrincipal p, Long id) {
        AvisoProducto a = avisos.findByIdAndEmpresaId(id, p.empresaId())
                .orElseThrow(() -> new RecursoNoEncontradoException("Aviso no encontrado."));
        if (AvisoProducto.PENDIENTE.equals(a.getEstado())) {
            a.setEstado(AvisoProducto.DESCARTADO);
            a.setCerradoEn(java.time.LocalDateTime.now());
            avisos.save(a);
        }
    }
}
