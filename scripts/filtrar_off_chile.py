#!/usr/bin/env python3
"""
Filtra el volcado CSV de Open Food Facts (o de sus proyectos hermanos) y deja los productos chilenos.

Incluye un producto si:
  - tiene "Chile" entre sus países de venta (countries_tags), o
  - su código de barras empieza con 780 (prefijo de GS1 Chile): muchos productos chilenos no traen el país marcado.
Usa --solo-pais-chile para quedarte únicamente con el primer criterio.

Uso:
  1) Descarga (en tu computador), sin descomprimir:
     Alimentos:   https://static.openfoodfacts.org/data/en.openfoodfacts.org.products.csv.gz   (~0,9 GB)
     Cosméticos:  https://static.openbeautyfacts.org/data/en.openbeautyfacts.org.products.csv.gz
     Mascotas:    https://static.openpetfoodfacts.org/data/en.openpetfoodfacts.org.products.csv.gz
     Otros:       https://static.openproductsfacts.org/data/en.openproductsfacts.org.products.csv.gz
  2) python filtrar_off_chile.py en.openfoodfacts.org.products.csv.gz catalogo_chile.tsv
  3) Sube catalogo_chile.tsv a POST /api/owner/catalogo/importar (campo "archivo", token de dueño).

Lee en streaming (no carga los 9 GB en memoria). Columnas de salida: codigo, nombre, marca, cantidad, categoria, imagen.
Datos: (c) Open Food Facts contributors, licencia ODbL. Las imágenes son CC BY-SA: solo se guarda su dirección web.
"""
import csv
import gzip
import re
import sys

csv.field_size_limit(10**8)
GTIN = re.compile(r"^(\d{8}|\d{12,14})$")
IMAGEN = re.compile(r"^https://[a-z0-9.-]+\.(openfoodfacts|openbeautyfacts|openpetfoodfacts|openproductsfacts)\.org/\S{1,400}$")
COLUMNAS_IMAGEN = ("image_front_small_url", "image_small_url", "image_front_url", "image_url")


def limpiar(s: str) -> str:
    return re.sub(r"[\t\r\n]+", " ", (s or "")).strip()


def imagen_de(fila: dict) -> str:
    for col in COLUMNAS_IMAGEN:
        url = limpiar(fila.get(col))
        if IMAGEN.match(url):
            return url
    return ""


def main(entrada: str, salida: str, solo_pais: bool) -> None:
    abrir = gzip.open if entrada.endswith(".gz") else open
    total = guardados = con_foto = por_prefijo = 0
    with abrir(entrada, "rt", encoding="utf-8", newline="") as f, open(salida, "w", encoding="utf-8", newline="") as out:
        lector = csv.DictReader(f, delimiter="\t", quoting=csv.QUOTE_NONE)
        out.write("codigo\tnombre\tmarca\tcantidad\tcategoria\timagen\n")
        for fila in lector:
            total += 1
            codigo = limpiar(fila.get("code"))
            es_pais = "en:chile" in (fila.get("countries_tags") or "")
            es_prefijo = (not solo_pais) and codigo.startswith("780")
            if not (es_pais or es_prefijo):
                continue
            nombre = limpiar(fila.get("product_name_es") or fila.get("product_name") or fila.get("generic_name"))
            if not GTIN.match(codigo) or not nombre:
                continue
            imagen = imagen_de(fila)
            out.write("\t".join([codigo, nombre, limpiar(fila.get("brands")), limpiar(fila.get("quantity")),
                                 limpiar(fila.get("categories")), imagen]) + "\n")
            guardados += 1
            con_foto += 1 if imagen else 0
            por_prefijo += 1 if (es_prefijo and not es_pais) else 0
            if guardados % 5000 == 0:
                print(f"{guardados} productos ({total} filas leídas)...", file=sys.stderr)
    print(f"Listo: {guardados} productos de {total} filas -> {salida}")
    print(f"  con foto: {con_foto} | agregados solo por el prefijo 780: {por_prefijo}")


if __name__ == "__main__":
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    if len(args) != 2:
        sys.exit(__doc__)
    main(args[0], args[1], "--solo-pais-chile" in sys.argv)
