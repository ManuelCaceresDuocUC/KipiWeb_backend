package com.posbarlacteo.PosBarLacteo.model;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * Copia de la foto de un producto del catálogo (una por código de barras, compartida entre empresas).
 * Solo se guarda cuando alguna empresa agrega el producto a su inventario. La foto es un dato público de referencia
 * (Open Food Facts, CC BY-SA) y se sirve sin sesión, con caché larga, para poder usarla en etiquetas &lt;img&gt;.
 */
@Entity
@Table(name = "catalogo_imagen")
@Getter
@Setter
public class CatalogoImagen {

    @Id
    @Column(name = "codigo_barras", length = 60)
    private String codigoBarras;

    @Column(name = "tipo", nullable = false, length = 40)
    private String tipo;

    @Column(name = "datos", nullable = false, columnDefinition = "MEDIUMBLOB")
    private byte[] datos;

    @Column(name = "copiada_en", nullable = false)
    private LocalDateTime copiadaEn = LocalDateTime.now();
}
