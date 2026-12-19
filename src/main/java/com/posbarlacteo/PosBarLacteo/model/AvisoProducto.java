package com.posbarlacteo.PosBarLacteo.model;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * Aviso al administrador: en caja se escaneó un código que la empresa no tiene y se cobró solo el monto.
 * El administrador lo resuelve creando el producto (el aviso se cierra solo) o descartándolo.
 */
@Entity
@Table(name = "avisos_producto", indexes = {
    @Index(name = "idx_aviso_empresa_estado", columnList = "empresa_id, estado")
})
@Getter
@Setter
public class AvisoProducto {

    public static final String PENDIENTE = "PENDIENTE";
    public static final String RESUELTO = "RESUELTO";
    public static final String DESCARTADO = "DESCARTADO";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "empresa_id", nullable = false)
    private Long empresaId;

    @Column(name = "sucursal_id")
    private Long sucursalId;

    @Column(name = "venta_id")
    private Long ventaId;

    @Column(name = "codigo_barras", nullable = false, length = 50)
    private String codigoBarras;

    /** Lo que el cajero cobró por esa unidad. */
    @Column(nullable = false)
    private Double monto;

    @Column(length = 60)
    private String cajero;

    @Column(nullable = false, length = 12)
    private String estado = PENDIENTE;

    @Column(name = "creado_en", nullable = false)
    private LocalDateTime creadoEn = LocalDateTime.now();

    @Column(name = "cerrado_en")
    private LocalDateTime cerradoEn;
}
