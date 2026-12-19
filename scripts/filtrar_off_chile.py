#!/usr/bin/env python3
"""
Filtra el volcado CSV de Open Food Facts y deja solo los productos vendidos en Chile.

Uso:
  1) Descarga (en tu computador):
     https://static.openfoodfacts.org/data/en.openfoodfacts.org.products.csv.gz   (~0,9 GB)
  2) python filtrar_off_chile.py en.openfoodfacts.org.products.csv.gz catalogo_chile.tsv
  3) Sube catalogo_chile.tsv a POST /api/owner/catalogo/importar (campo "archivo", token de dueño).

Lee en streaming (no carga los 9 GB en memoria). Columnas de salida: codigo, nombre, marca, cantidad, categoria.
Datos: (c) Open Food Facts contributors, licencia ODbL.
"""
import csv
import gzip
import re
import sys

csv.field_size_limit(10**8)
GTIN = re.compile(r"^(\d{8}|\d{12,14})$")


def limpiar(s: str) -> str:
    return re.sub(r"[\t\r\n]+", " ", (s or "")).strip()


def main(entrada: str, salida: str) -> None:
    abrir = gzip.open if entrada.endswith(".gz") else open
    total = guardados = 0
    with abrir(entrada, "rt", encoding="utf-8", newline="") as f, open(salida, "w", encoding="utf-8", newline="") as out:
        lector = csv.DictReader(f, delimiter="\t", quoting=csv.QUOTE_NONE)
        out.write("codigo\tnombre\tmarca\tcantidad\tcategoria\n")
        for fila in lector:
            total += 1
            if "en:chile" not in (fila.get("countries_tags") or ""):
                continue
            codigo = limpiar(fila.get("code"))
            nombre = limpiar(fila.get("product_name_es") or fila.get("product_name") or fila.get("generic_name"))
            if not GTIN.match(codigo) or not nombre:
                continue
            marca = limpiar(fila.get("brands"))
            cantidad = limpiar(fila.get("quantity"))
            categoria = limpiar(fila.get("categories"))
            out.write("\t".join([codigo, nombre, marca, cantidad, categoria]) + "\n")
            guardados += 1
            if guardados % 5000 == 0:
                print(f"{guardados} productos de Chile ({total} filas leídas)...", file=sys.stderr)
    print(f"Listo: {guardados} productos de Chile de {total} filas -> {salida}")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
