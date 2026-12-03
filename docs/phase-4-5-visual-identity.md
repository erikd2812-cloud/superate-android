# Fase 4.5 — Identidad visual y recursos locales

## Reglas inalterables de marca
- El PNG maestro oficial de Supérate se conserva íntegro e inmutable.
- El recurso maestro completo (incluido el texto inferior «REGISTRO DE ESPECIALIDADES») se usa en pantallas y recursos de marca donde corresponda.
- Solo el icono de aplicación usa una copia derivada del maestro en la que se elimina exclusivamente el letrero inferior «REGISTRO DE ESPECIALIDADES». No se altera el texto SUPÉRATE, la antorcha, el libro, las insignias ni la marca verde.
- El collage conceptual aprobado es una referencia estética, no un logotipo ni un recurso oficial.
- El maestro se empaqueta en `app/src/main/assets/branding/superate_logo_master.png`.
- El foreground derivado del icono se empaqueta como recurso Android en `app/src/main/res/drawable-nodpi/superate_launcher_foreground.png`.
- CI comprueba dimensiones, formato RGBA y SHA-256 de ambos recursos para impedir sustituciones o modificaciones accidentales.

## Empaquetado y persistencia local
- Todos los recursos gráficos necesarios para la experiencia inicial se incluyen dentro del APK; el primer arranque no depende de Internet para mostrar identidad visual, icono, splash ni recursos locales.
- El maestro y el foreground del icono se copian/instalan en el almacenamiento interno privado de la aplicación y permanecen disponibles sin conexión y entre reinicios/actualizaciones normales.
- El catálogo de insignias ya usa recursos empaquetados y caché local; la Fase 4.5 debe preservar ese comportamiento.
- No usar almacenamiento externo compartido ni solicitar permisos de archivos para estos recursos.
- Las actualizaciones de recursos, si se implementan, deben validarse y no borrar la última copia local válida cuando no haya red.
- Desinstalar la aplicación puede eliminar su almacenamiento privado; no prometer persistencia después de desinstalar.

## Temas visuales oficiales
La APK debe ofrecer exactamente estos temas, con preferencia guardada localmente:
1. Claro
2. Oscuro
3. Automático
4. Rosa
5. Magenta
6. Violeta
7. Verde
8. Amarillo
9. Naranja
10. Azul
11. Nocturno (negro profundo)
12. Ártico (blanco puro)

Los temas personalizados son exclusivos de la APK. No trasladarlos a Supérate Web. Los colores deben ser sutiles, legibles y accesibles; el cambio de tema no debe alterar la estructura ni el comportamiento funcional de las pantallas.

## Alcance visual
- Icono Android adaptable.
- Splash screen y recursos de autenticación.
- Componentes de navegación, menú lateral, tarjetas, botones, campos y estados.
- Pantallas de usuario y administración, manteniendo permisos y flujos actuales.
- Tipografía, jerarquía, espaciado, iconografía y contraste.
- Adaptación a tamaños de pantalla y escalas de fuente.
- Mantener ocultas las fotos de perfil dentro del chat grupal.
- Mantener el resto de pantallas y funciones; esta fase es de identidad visual, no de rediseño funcional.

## Criterios de cierre
- Verificación de que el APK contiene todos los recursos visuales esenciales.
- Verificación de que los recursos locales se recuperan sin conexión.
- Verificación de que la preferencia de tema sobrevive al cierre y reapertura.
- CI de compilación y pruebas automatizadas correcto.
- Pruebas físicas y E2E quedan para la Fase 5.
