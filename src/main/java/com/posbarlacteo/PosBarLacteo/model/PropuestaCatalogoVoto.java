package com.posbarlacteo.PosBarLacteo.model;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;

/** Lo que una empresa escribió al crear el producto. Una por empresa y código. */
@Entity
@Table(name = "propuestas_catalogo_votos",
    uniqueConstraints = @UniqueConstraint(name = "uk_voto_codigo_empresa", columnNames = {"codigo_barras", "empresa_id"}),
    indexes = @Index(name = "idx_voto_codigo", columnList = "codigo_barras"))
@Getter
@Setter
public class PropuestaCatalogoVoto {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "codigo_barras", nullable = false, length = 60)
    private String codigoBarras;

    @Column(name = "empresa_id", nullable = false)
    private Long empresaId;

    @Column(nullable = false, length = 255)
    private String nombre;

    @Column(length = 255)
    private String categoria;

    @Column(nullable = false)
    private LocalDateTime creado = LocalDateTime.now();
}
