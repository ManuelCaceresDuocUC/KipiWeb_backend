package com.posbarlacteo.PosBarLacteo.model;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * Catálogo compartido de productos (datos de referencia: código de barras, nombre, marca, contenido, categoría).
 * NO lleva precio, costo ni stock: eso es de cada empresa y vive en pos_productos / inventario_sucursal.
 * Es de solo lectura para las empresas; ninguna puede modificar los datos de otra.
 */
@Entity
@Table(name = "catalogo_global")
@Getter
@Setter
public class CatalogoGlobal {

    /** Origen de los datos: OFF = Open Food Facts (ODbL; exige atribución). */
    public static final String FUENTE_OFF = "OFF";
    /** Dato propio de KIPIPOS: viene de una propuesta aprobada o de una edición del dueño. Las cargas masivas no lo pisan. */
    public static final String FUENTE_KIPI = "KIPI";

    @Id
    @Column(name = "codigo_barras", length = 60)
    private String codigoBarras;

    @Column(nullable = false, length = 255)
    private String nombre;

    @Column(length = 120)
    private String marca;

    /** Contenido neto tal como viene en la etiqueta ("140 g", "1 L"). */
    @Column(length = 60)
    private String cantidad;

    /** Categoría de referencia (texto libre de la fuente); no crea categorías en las empresas. */
    @Column(length = 255)
    private String categoria;

    /** Dirección de la foto del frente del producto (se muestra desde el servidor de origen; no se copia). */
    @Column(name = "imagen_url", length = 500)
    private String imagenUrl;

    @Column(nullable = false, length = 20)
    private String fuente = FUENTE_OFF;

    @Column(name = "actualizado")
    private LocalDateTime actualizado = LocalDateTime.now();
}
