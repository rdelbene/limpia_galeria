# Limpia Galería

App Android (pensada para el Motorola Edge 50 Ultra, Android 11+) que busca fotos que sobran y las manda a la papelera de Android. Las fotos se analizan en el celular y no se mandan a ningún lado; internet se usa solo para buscar y bajar versiones nuevas de la app. No borra nada sin la confirmación de Android.

- **Parecidas:** misma carpeta, sacadas con poca diferencia de tiempo y con la misma escena. Propone conservar la mejor: nitidez (medida a 2048 px, sin contar el grano ni la diferencia de luz) y luz y color combinados en un puntaje donde la nitidez pesa más (ver `Grouping.scores`). Las fotos del grupo van ordenadas de mejor a peor. El original y su copia `_HDRx` de Nivel HDR (o el JPG y el DNG de una toma) cuentan como una sola foto.
- **Copias:** archivos idénticos (SHA-256) en cualquier carpeta, y fotos recomprimidas por WhatsApp. Las segundas son una sospecha y no vienen marcadas.
- **Borrosas:** mide la nitidez por zonas, para no confundir un fondo desenfocado con una foto movida. No vienen marcadas. Solo mira DCIM.
- **Capturas y WhatsApp viejas:** según la antigüedad elegida en Ajustes. No vienen marcadas.
- **Videos pesados y repetidos:** ordenados por tamaño; idénticos por SHA-256 (marcados) o el mismo video en otra calidad (misma duración y mismo cuadro del medio, sin marcar).
- **Las mejores:** las 10, 20, 50 o 100 mejores fotos, una por escena (`Best.kt`). Mitad técnica (nitidez, luz, color, contraste, sombras) y mitad belleza, según el modelo NIMA de idealo (Apache 2.0), que corre en el celular (`Nima.kt`, `assets/nima.bin`). No borra: sirve para marcar favoritas o compartir.
- **Videos cortitos:** grabaciones de la cámara de menos de 3 segundos (ajustable).
- **Descargas pesadas:** archivos de la carpeta Download que no son fotos ni videos. Necesita "Acceso a todos los archivos" (opcional). Como Android solo tiene papelera para fotos y videos, usa una propia (`Files.kt`): `Download/.limpia_papelera/<momento>/<ruta original>`, que se vacía a los 30 días.
- **Widget:** espacio que se puede liberar y espacio libre.
- **Modo rápido:** una foto por vez; a la derecha se conserva, a la izquierda se marca. Con toda la galería o dentro de una lista. Se puede deshacer, y nada se mueve hasta confirmarlo.
- **Papelera:** recuperar o borrar para siempre.

Cada foto muestra nombre y carpeta. Al tocarla se abre en grande con las acciones de ese menú; el círculo la marca.

Se puede buscar de nuevo todo o un solo ítem, con o sin lo que se eligió conservar. Si una foto vuelve de la papelera, su grupo reaparece.

Lo último que se hizo se puede deshacer con la barra que aparece abajo o desde "Deshacer" en el inicio.

Las favoritas están protegidas. El análisis corre en segundo plano; después del primero, solo mira lo nuevo.

## Código
`ImageMath.kt` y `Grouping.kt` tienen toda la detección y no usan nada de Android. `Scanner.kt` analiza, `Store.kt` guarda lo medido, `Results.kt` arma las categorías y el resto son pantallas. Sin librerías externas.

Cada push compila el APK con GitHub Actions y lo publica como release `build-N`, con firma fija: se instala encima de la anterior.

## Actualizaciones
`Updater.kt` compara el número de la última release `build-N` con el instalado, al abrir la app. No usa notificaciones: el aviso es un cartel en el inicio. Si hay una más nueva avisa, la baja, revisa tamaño, SHA-256, paquete y versión, y se la pasa al instalador de Android, que pide confirmación y exige la misma firma. El texto que se ve en el aviso es el mensaje del último commit. Las compilaciones fallidas se publican como pre-release, para que la app no las tome.
