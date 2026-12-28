package com.posbarlacteo.PosBarLacteo.dte;

/** Una línea del documento. Montos en pesos enteros, con IVA incluido (así se cobra al público). */
public record LineaDte(String nombre, double cantidad, long precioUnitario, long monto) {

    /** Largo máximo del nombre de un ítem en el formato del SII (NmbItem). */
    private static final int LARGO_MAXIMO_NOMBRE = 80;

    public LineaDte {
        if (nombre != null && nombre.length() > LARGO_MAXIMO_NOMBRE) {
            int fin = LARGO_MAXIMO_NOMBRE;
            if (Character.isHighSurrogate(nombre.charAt(fin - 1))) {
                fin--; // no partir un carácter por la mitad
            }
            nombre = nombre.substring(0, fin).stripTrailing();
        }
    }
}
