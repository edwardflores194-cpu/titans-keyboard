#!/usr/bin/env python3
"""Genera las listas de palabras del autocompletar de Titans Keyboard (v0.2.7).

Fuente: wordfreq 3.1.1 (Robyn Speer), datos bajo CC BY-SA 4.0. Ver
THIRD_PARTY_LICENSES.md. Uso:
  python3 -I generar_diccionario.py <carpeta wordfreq/data> <carpeta de salida>
Salida: palabras-es.txt y palabras-en.txt, una palabra por línea, de la más frecuente a la menos.
"""
import gzip, re, sys, unicodedata
import msgpack

MAXIMO = 40_000
SOLO_LETRAS = re.compile(r"^[^\W\d_]+$")
# Palabras ofensivas que el teclado nunca sugiere desde el diccionario (el usuario puede escribirlas y,
# si las usa, su motor propio las aprende). Lista propia, corta y a propósito incompleta.
OFENSIVAS = set("""
puta puto putas putos pendejo pendeja pendejos cabrón cabron cabrona chingada chingado chingar verga
coño joder jodido jodida mierda culo culero culera marica maricón maricon mamón mamada zorra perra
fuck fucking fucked fucker shit bitch bitches asshole dick pussy cunt bastard whore slut motherfucker
nigga nigger fag faggot retard
""".split())
# En inglés estas van siempre con mayúscula.
MAYUSCULA_EN = {w: w.capitalize() for w in """monday tuesday wednesday thursday friday saturday sunday
january february april june july august september october november december english spanish american
mexico mexican america christmas""".split()}
MAYUSCULA_EN["i"] = "I"

def cargar(ruta):
    with gzip.open(ruta, "rb") as f:
        datos = msgpack.load(f, raw=False)
    cabeza, cubos = datos[0], datos[1:]
    assert cabeza.get("format") == "cB", cabeza
    for cubo in cubos:
        for palabra in cubo:
            yield palabra

def lista(ruta, idioma):
    vistas, salida = set(), []
    unicas = {"es": set("a y o e u".split()), "en": {"a", "i"}}[idioma]
    for p in cargar(ruta):
        p = unicodedata.normalize("NFC", p)
        if not SOLO_LETRAS.match(p) or p in OFENSIVAS or p in vistas:
            continue
        if len(p) == 1 and p not in unicas:
            continue
        if len(p) > 24:
            continue
        vistas.add(p)
        salida.append(MAYUSCULA_EN.get(p, p) if idioma == "en" else p)
        if len(salida) >= MAXIMO:
            break
    return salida

def main():
    datos, destino = sys.argv[1], sys.argv[2]
    for idioma in ("es", "en"):
        palabras = lista(f"{datos}/large_{idioma}.msgpack.gz", idioma)
        with open(f"{destino}/palabras-{idioma}.txt", "w", encoding="utf-8", newline="\n") as f:
            f.write("\n".join(palabras) + "\n")
        print(idioma, len(palabras), palabras[:15])

if __name__ == "__main__":
    main()
