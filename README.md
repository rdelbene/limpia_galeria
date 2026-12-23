# Limpia Galería

App Android (pensada para el Motorola Edge 50 Ultra, Android 11+) que busca fotos que sobran y las manda a la papelera de Android. No tiene permiso de internet: todo se analiza en el celular. No borra nada sin la confirmación de Android.

- **Parecidas:** misma carpeta, sacadas con poca diferencia de tiempo y con la misma escena. Propone conservar la mejor según nitidez, exposición y caras. El original y su copia `_HDRx` de Nivel HDR (o el JPG y el DNG de una toma) cuentan como una sola foto.
- **Copias:** archivos idénticos (SHA-256) en cualquier carpeta, y fotos recomprimidas por WhatsApp. Las segundas son una sospecha y no vienen marcadas.
- **Borrosas:** mide la nitidez por zonas, para no confundir un fondo desenfocado con una foto movida. No vienen marcadas. Solo mira DCIM.
- **Capturas y WhatsApp viejas:** según la antigüedad elegida en Ajustes. No vienen marcadas.
- **Papelera:** recuperar o borrar para siempre.

Las favoritas están protegidas. El análisis corre en segundo plano; después del primero, solo mira lo nuevo.

## Código
`ImageMath.kt` y `Grouping.kt` tienen toda la detección y no usan nada de Android. `Scanner.kt` analiza, `Store.kt` guarda lo medido, `Results.kt` arma las categorías y el resto son pantallas. Sin dependencias externas.

Cada push compila el APK con GitHub Actions y lo publica como release `build-N`, con firma fija: se instala encima de la anterior.
