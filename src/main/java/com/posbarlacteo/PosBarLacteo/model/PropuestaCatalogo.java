package com.posbarlacteo.PosBarLacteo.model;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * Producto que varias empresas crearon con el mismo código de barras y que el catálogo global todavía no tiene.
 * Cuando lo piden suficientes empresas distintas pasa a POR_REVISAR y el dueño de KIPIPOS decide si entra al catálogo.
 * Nunca guarda precio, costo ni stock, y no modifica el producto de ninguna empresa.
 */
@Entity
@Table(name = "propuestas_catalogo", indexes = {
    @Index(name = "idx_propuesta_estado", columnList = "estado, actualizado")
})
@Getter
@Setter
public class PropuestaCatalogo {

    public static final String ACUMULANDO = "ACUMULANDO";
    public static final String POR_REVISAR = "POR_REVISAR";
    public static final String APROBADA = "APROBADA";
    public static final String DESCARTADA = "DESCARTADA";

    @Id
    @Column(name = "codigo_barras", length = 60)
    private String codigoBarras;

    @Column(nullable = false, length = 14)
    private String estado = ACUMULANDO;

    /** Nombre más repetido entre las empresas (a igualdad, el más reciente). */
    @Column(name = "nombre_sugerido", nullable = false, length = 255)
    private String nombreSugerido;

    @Column(name = "categoria_sugerida", length = 255)
    private String categoriaSugerida;

    /** Empresas distintas que lo crearon. */
    @Column(nullable = false)
    private Integer empresas = 0;

    @Column(nullable = false)
    private LocalDateTime creado = LocalDateTime.now();

    @Column(nullable = false)
    private LocalDateTime actualizado = LocalDateTime.now();

    @Column(name = "resuelto_en")
    private LocalDateTime resueltoEn;
}
