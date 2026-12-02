# WordLoop · Contexto técnico para continuar el proyecto

Este documento describe el código verificado de **WordLoop 1.3.3** (`versionCode = 5`). Las rutas se refieren a la raíz del repositorio. Los puntos marcados **NO VERIFICADO** necesitan evidencia adicional. Los números de versión visibles describen el código fuente y no implican que se haya publicado un APK.

## 1. Producto y público

WordLoop es una app Android de flashcards para guardar y recordar palabras y expresiones en inglés. Está pensada para estudiantes que quieren construir un vocabulario personal y repasar en ambos sentidos. Cada acepción puede tener una traducción española o japonesa, etiquetas, IPA, ejemplos y una guía de uso en inglés. Se pueden cargar tarjetas a mano o revisar sugerencias por acepción antes de guardarlas.

La biblioteca, las tarjetas guardadas y el repaso funcionan sin conexión. Las consultas de diccionario son en línea. La traducción automática y la generación con IA son opcionales y dependen de modelos locales y de su disponibilidad. El repositorio público usa MIT para el código original. Los diccionarios, los modelos, las marcas y las dependencias tienen sus propios términos. [Licencia](LICENSE) · [Atribuciones](THIRD_PARTY_NOTICES.md)

## 2. Stack y configuración

| Elemento | Valor verificado |
| --- | --- |
| Proyecto | Gradle Kotlin DSL, raíz `DiegoVocabCards`, módulo único `:app`. |
| Android | `applicationId` y namespace `com.example.diegovocabcards`. `minSdk = 26`, `compileSdk = 37`, `targetSdk = 37`. |
| Build | Gradle Wrapper **9.6.0**, Android Gradle Plugin **9.5.3**, plugin Compose de Kotlin **2.4.21**, KSP **2.3.14**. |
| JVM | El criterio del daemon pide **JDK 25**. El código fuente y la compatibilidad Java apuntan a **Java 17**. Core library desugaring **2.1.5** habilita APIs compatibles, como las de tiempo. |
| Interfaz | Kotlin, Jetpack Compose, Material 3, BOM **2026.02.01**. Activity Compose **1.8.0**, Lifecycle Runtime KTX **2.6.1**, Core KTX **1.19.1**. XML para configuración de Android, recursos, reglas de respaldo y FileProvider. |
| Datos | Room Runtime y Compiler **2.8.5**, SQLite, esquema **9**. |
| Repaso | `io.github.open-spaced-repetition:fsrs:1.0.0`, implementación Java de **FSRS-6**. |
| Diccionario | **jsoup 1.24.1**, API MediaWiki de Wiktionary y respaldo Free Dictionary API. |
| Traducción e IA | ML Kit Translation **17.0.3**, Language ID **17.0.6**, GenAI Prompt **1.0.0-beta5** para Gemini Nano mediante AICore. |
| Audio | `android.speech.tts.TextToSpeech`, utilizando una voz inglesa instalada y apta para síntesis local. |
| Pruebas | JUnit **4.13.2**, AndroidX JUnit **1.3.0**, Espresso **3.7.0**, Compose UI Test según el BOM. |

Fuentes de configuración: [app/build.gradle.kts](app/build.gradle.kts), [gradle/libs.versions.toml](gradle/libs.versions.toml), [gradle-wrapper.properties](gradle/wrapper/gradle-wrapper.properties), [criterio del daemon](gradle/gradle-daemon-jvm.properties) y [settings.gradle.kts](settings.gradle.kts). Las bibliotecas vienen de repositorios declarados en Gradle. El proyecto no configura Firebase ni un servidor propio.

## 3. Arquitectura, estado e inyección

- **Una Activity, UI declarativa y ViewModel.** `MainActivity` es el punto de entrada y entrega el ViewModel, las preferencias y la pronunciación a Compose. `VocabCardsApp` observa flujos de Room y organiza navegación, borradores y sesiones. El estado de pantalla y parte del estado de sesión usan `rememberSaveable` y un `SaveableStateHolder`.
- **Datos.** `VocabularyModel` recibe `Application` y `VocabularyDatabase`. Coordina guardado, borrado, importación y ajustes. Lee los DAO de Room directamente. Las transacciones mantienen juntos los datos relacionados. `MainActivity` conserva la lectura de preferencias antiguas hasta que haya ajustes en Room.
- **Inyección manual.** El constructor de producción obtiene Room desde la instancia compartida. Las pruebas pasan una base de datos de prueba. Proveedores suspendidos, el generador de guías y el reloj tienen parámetros sustituibles. No se observó Hilt, Dagger ni Koin.
- **Navegación propia en Compose.** Un enum de pantallas y funciones de apertura, regreso y guardado sustituyen a un grafo externo. La barra principal tiene **Home** y **Library**. La antigua ruta Review se redirige a Home al recuperar estado.
- **Un solo editor.** Add Card y Edit Card usan `CardEditor` con el mismo formulario, comparadores y validación. Edit Card recibe los datos guardados y permite protegerlos hasta confirmar. Agregar una mejora de edición en el componente compartido evita dos implementaciones.
- **Sugerencias.** El editor espera 600 ms al escribir, hace la consulta de diccionario y mantiene propuestas por contexto. Puede solicitar traducción local y Nano por separado. Los estados de cada proveedor se muestran en Compose. Los cambios manuales y la escritura final se gestionan aparte de las sugerencias asíncronas.

## 4. Estructura y archivos clave

Los archivos Kotlin de la aplicación que se enumeran a continuación están bajo [app/src/main/java/com/example/diegovocabcards](app/src/main/java/com/example/diegovocabcards/).

```text
MainActivity.kt              Inicio, preferencias heredadas, tema y texto compartido.
VocabCardsApp.kt             Pantallas, destinos, estado de sesión y retorno desde edición.
VocabularyModel.kt          Operaciones de biblioteca, borradores, guías, importación y ajustes.
VocabularyScreens.kt        Biblioteca, modos List y Progress, filtros y práctica.
LibraryOrder.kt              Orden de filas con fechas, estados y direcciones de repaso.
CardEditor.kt               Formulario compartido, acepciones, comparadores y guardado.
EditorRequests.kt           Estado de solicitudes, deduplicación durante el borrador y coordinación Nano.
Dictionary.kt                Consultas, caché de acepciones y reconsulta de pronunciaciones.
Wiktionary.kt                Extracción de acepciones, equivalencias, IPA y atribución.
MeaningRanking.kt           Orden de acepciones y agrupación de variantes próximas.
SenseTranslation.kt         Adaptador de ML Kit Translation, formato y validación de equivalencias.
TranslationComparison.kt    Comparación de traducciones y filas de selección reutilizables.
Pronunciation.kt            IPA preferido, variantes regionales y síntesis con TextToSpeech.
PronunciationComparison.kt  Comparador de IPA actual, fuentes, variantes y acciones de generación.
IpaSuggestion.kt            Contexto, prompt británico y validación de formato IPA para Nano.
NanoSenseOptions.kt         Cliente Prompt API, traducciones y primitivas generativas breves.
UsageNote.kt                Generación de guías, formato, comprobación de idioma y modelos.
UsageNoteContent.kt         Presentación de guías y ejemplos.
ReviewGuide.kt              Edición desde repaso y lectura o generación de la guía.
ScheduledReview.kt          Disponibilidad, ciclo del repaso, calificaciones y cola rápida.
StudyPresentation.kt        Frente, reverso, audio y ajuste del texto al ancho de la tarjeta.
StudyHints.kt               Pistas de contexto para preguntas ambiguas.
ReviewOptions.kt            Ajustes de intervalos e historial por sentido.
SmartSchedulingOptions.kt  Interruptores para dispersión, fuzzing y espaciado.
VoiceOptions.kt             Selector de voces, muestras y estados de disponibilidad.
FirstRun.kt                 Inicio vacío, selección de idioma, muestra y actividad de estudio.
BackupOptions.kt            Selección de archivos y confirmación de restauración.
CardPackActions.kt          Compartir selección, previsualizar e importar paquetes.
WordLoopComponents.kt       Controles y secciones visuales reutilizables.
data/VocabularyDatabase.kt Entidades, DAO de vocabulario, Room y migraciones.
data/ReviewDao.kt            Eventos, último estado, cola de turnos y registro transaccional.
data/LibraryBackup.kt       Preferencias de biblioteca, validación, instantánea y restauración.
data/BackupFormat.kt        Serialización y compatibilidad de respaldos DVC.
data/CardPack.kt            Formato JSON WLP de intercambio de tarjetas.
review/Fsrs.kt              Núcleo de programación FSRS, retención e intervalos.
review/SmartScheduling.kt  Ajustes de fechas por dispersión y fuzzing.
review/StudyQueue.kt        Elegibilidad, separación, sorteo y tanda rápida.
ui/theme/                   Tipografía, colores y tema claro u oscuro.
```

- [app/src/main/AndroidManifest.xml](app/src/main/AndroidManifest.xml) declara entrada compartida, internet, FileProvider y reglas de respaldo.
- [app/src/main/res/](app/src/main/res/) contiene textos, iconos, configuración de respaldo y temas Android.
- [app/src/main/assets/](app/src/main/assets/) conserva atribuciones y recursos compartidos con la app.
- [app/schemas/](app/schemas/) contiene los esquemas Room versionados. Se usan también para comprobar migraciones.
- [app/src/test/](app/src/test/) contiene pruebas JVM de FSRS, selección, variantes IPA, diccionario y traducción.
- [app/src/androidTest/](app/src/androidTest/) contiene recorridos en Compose, pruebas de Room, copias, migración, actualización y editores.
- [gradle/](gradle/) contiene el catálogo, wrapper y criterio de JVM. [app/build.gradle.kts](app/build.gradle.kts) configura compilación, versión y nombres de APK.
- [README.md](README.md), [CONTRIBUTING.md](CONTRIBUTING.md) y [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) son documentación pública. La copia de desarrollo también contiene `docs/ARCHITECTURE.md`, `docs/STATUS.md`, `docs/ROADMAP.md` y `docs/SMART_REVIEW.md`, con contexto histórico y validaciones.

## 5. Datos y repaso

| Entidad | Responsabilidad |
| --- | --- |
| `Entry` | Agrupa por texto inglés, con identificador numérico y restricción de unicidad en el texto. |
| `Sense` | Acepción identificada por texto estable, normalmente UUID. Referencia a Entry y guarda traducción, idioma, ejemplos, definición, sinónimos, clases, fuentes, guía e IPA. El campo histórico `spanish` guarda la traducción también cuando `language = "ja"`. |
| `CardTag` | Relación entre una acepción y una etiqueta. |
| `ReviewEvent` | Clave por acepción, dirección y turno. Guarda calificación, fase FSRS, paso, estabilidad, dificultad, instante de repaso y vencimiento. |
| `LibrarySettings` | Una fila con tema, idioma predeterminado, voz, audio automático y parámetros de intervalos. |
| `SmartReviewSettings` | Una fila con dispersión, fuzzing y espaciado adaptativo. Si falta, la app habilita las tres opciones. Si existe, la respeta. |

`Card` es una proyección combinada para la UI. Room almacena los datos en el archivo privado `vocabulary.db`. Declara una migración explícita 1 → 2 y migraciones automáticas de 2 a 9. La base queda excluida del respaldo automático en la nube de Android. Al editar IPA o traducción se conserva el ID de acepción. Al borrar, las etiquetas y los eventos correspondientes se eliminan por cascada.

Las palabras provienen del usuario, del texto compartido o de un paquete importado. Wiktionary aporta acepciones sugeridas y, cuando hay evidencia suficiente, traducciones, ejemplos o IPA. Free Dictionary API cubre algunos faltantes. Las fuentes y revisiones relevantes se conservan con los campos aplicados. La práctica de muestra usa datos independientes de la biblioteca.

**Repaso.** FSRS calcula por dirección y acepción. El sentido puede ser mixto o elegido explícitamente. Again, Hard, Good y Easy guardan un evento. Una pregunta nueva carece de eventos. La cola combina preguntas nuevas y vencidas, puede incorporar las que vencen durante la sesión y evita repetir el término inglés entre las últimas **cinco** palabras distintas puntuadas. La selección usa pesos de urgencia y estado. Con espaciado adaptativo también pesa cercanía, dirección e historial del día. Quick Review permite hasta diez respuestas. Manual Practice recorre tarjetas sin añadir calificaciones. El código histórico de dirección dice `ES_EN` o `EN_ES` incluso para japonés. La etiqueta visible se calcula según la tarjeta.

**Traslado de datos.** `BackupFormat` escribe DVC 4 y lee DVC 1–4. Valida integridad y datos, con tope de 64 MiB. La restauración reemplaza biblioteca y ajustes dentro de una transacción después de confirmar. `.wlp` v1 transfiere hasta 1.000 tarjetas y 8 MiB, incluidas las atribuciones. Los paquetes se importan como tarjetas nuevas sin historial y se omiten duplicados. Ambos formatos contienen datos de usuario y deben tratarse como privados.

## 6. Funciones y pantallas

| Pantalla o recorrido | Funciones en el código actual |
| --- | --- |
| **Home / primer inicio** | Idioma español o japonés, crear tarjeta y muestra independiente. Con biblioteca, conteo de repaso, actividad local, Start Review, Quick Review y Manual Practice. |
| **Library** | Búsqueda, List y Progress, orden, filtros de idioma, etiquetas, estado y dirección, detalle, historial, edición, borrado e intercambio de paquetes. |
| **Add Card / Edit Card** | Entrada manual sin conexión, opciones de acepción al buscar, traducción ES/JA, atribución, Compare Translations, IPA editable y Compare Pronunciations, Usage Guide, ejemplos, clases y etiquetas. Permite continuar con otra tarjeta o acepción. |
| **Repaso programado / rápido / manual** | Pregunta, revelación, audio e IPA cuando corresponde, acciones sobre la tarjeta. El programado y el rápido muestran cuatro calificaciones y su intervalo. La práctica manual avanza sin cambiar fechas. |
| **Settings** | Idioma inicial, tema, voces, audio automático, intervalos, tres opciones de Smart Review, exportación y restauración. |
| **Compartir desde Android** | Recibe texto plano en un borrador editable. Protege la salida de un borrador con cambios. |

**Parcial o condicionado.** Las sugerencias dependen de la cobertura de las fuentes y el sentido elegido. ML Kit requiere la descarga inicial del modelo de idioma. Nano depende de AICore y de un modelo disponible. Compare Pronunciations consulta las fuentes existentes y retiene variantes identificadas. La regeneración explícita devuelve opciones seleccionables. El TTS depende de las voces instaladas. La disponibilidad y la calidad de Nano real en todos los teléfonos son **NO VERIFICADO**.

**Planeado o fuera del alcance actual.** El historial de producto pospone la evaluación de importación desde DuoCards. Las cuentas, sincronización en la nube, suscripciones, publicidad y funciones sociales quedaron fuera de la primera versión. La firma y el canal de una distribución futura requieren una decisión y validación separadas.

## 7. Límites, riesgos y deuda

- **Contención en Nano.** Las operaciones del editor comparten un mutex por borrador. Cambiar de acepción puede descartar el resultado anterior mientras su inferencia sigue ocupando el turno. Regenerar ejemplos puede solicitar el formato de una guía completa. La cola de prioridad global y los tiempos reales de inferencia son **NO VERIFICADO** como solución, pues aún no están implementados.
- **Traducción.** El adaptador contextualiza con definición o ejemplo y valida la forma del equivalente. Si el modelo modifica el delimitador o su formato, puede descartar un resultado útil. Hasta 60 segundos abarcan preparación y consulta. El código permite escribir el campo a mano.
- **IPA.** El análisis depende de las etiquetas y la relación con la acepción. IPA de entrada y IPA por sentido pueden discrepar. La validación de Nano comprueba forma, con precisión fonética **NO VERIFICADO**. La primera opción británica depende de la información de la fuente.
- **Esquema histórico.** Nombres como `spanish` y `ES_EN` se conservan por compatibilidad. Cambiarlos exige revisar migraciones, serialización y pruebas.
- **Firma y empaquetado.** La documentación histórica registra una corrección de arranque en Release por reubicación de clases con R8. `app/src/main/keepRules/rules.keep` conserva la regla pertinente. La continuidad de una firma de producción para usuarios existentes es **NO VERIFICADO** para este estado de código.
- **Pruebas físicas.** Nano, lectores de pantalla, voces locales y actualización con firma de uso diario requieren recorridos manuales en hardware apropiado. El emulador y los proveedores simulados cubren el comportamiento de la app. Sus resultados se deben citar por versión.
- **TODO/FIXME.** La búsqueda en archivos Kotlin de `app/src/` no encontró marcadores literales de ese tipo. Los pendientes se registran en esta sección y en la documentación de desarrollo.

## 8. Decisiones de diseño

1. **Datos locales y por acepción.** Permite estudiar sin internet y guardar traducciones, contexto y progreso diferentes para sentidos distintos.
2. **Direcciones independientes.** Reconocer una palabra y producirla son destrezas diferentes. Cada sentido de repaso tiene sus propios eventos y vencimientos.
3. **Comparadores con procedencia.** Diccionario, ML Kit y Nano tienen coberturas distintas. El usuario puede escoger la alternativa y revisar la atribución.
4. **Edición manual protegida.** Las sugerencias se asocian a la expresión y la acepción activas. El borrador y las transacciones conservan lo que ya se guardó hasta confirmar cambios.
5. **Interfaz compartida en inglés.** Se mantiene la misma estructura de edición para creación y modificación. El vocabulario, las traducciones y los ejemplos conservan su idioma.
6. **Respaldo e intercambio separados.** El respaldo conserva ajustes y programación. El intercambio agrega una selección con atribución y deja el historial en la biblioteca de origen.

## 9. Historial resumido

- **Base.** Del prototipo navegable al guardado en Room, etiquetas, edición de acepciones y consulta de diccionarios.
- **Estudio.** Integración de FSRS-6, progreso separado por dirección, intervalos configurables, audio local, guías de uso e IPA.
- **Uso diario.** Comparación de traducciones, notas por acepción, respaldo, repaso mixto, japonés, Quick Review y borrado desde estudio.
- **Publicación inicial.** La edición pública v1.0 incorporó licencia, avisos, plantillas y capturas con vocabulario de muestra. Su historial fue preparado para separar material interno.
- **Mejoras posteriores.** Programación inteligente y separación adaptativa, editor compartido, selección dinámica en sesiones, nombres de APK con versión, ajuste de texto largo y Compare Pronunciations.
- **1.3.3.** El árbol de trabajo consolida las mejoras de repaso y editor y el catálogo AGP 9.5.3. El código se puede compilar desde el repositorio. La existencia de una Release pública nueva con APK firmado es **NO VERIFICADO**.

## 10. Compilar, ejecutar y probar

1. Abrir la raíz del repositorio en Android Studio. Instalar **Android SDK Platform 37** y Platform Tools. Sincronizar Gradle y dejar que el wrapper resuelva las dependencias y el JDK del daemon según la configuración.
2. Crear o iniciar un emulador en Device Manager. Elegir **app** en la barra de Android Studio y pulsar **Run**. `local.properties` puede indicar la ubicación local del SDK. Android Studio lo genera y queda fuera de Git.
3. En Windows se usa `gradlew.bat`. En Linux o macOS, sustituirlo por `./gradlew`.

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:assembleDebugAndroidTest
.\gradlew.bat :app:connectedDebugAndroidTest
```

El último comando usa un emulador iniciado. Los casos de consultas reales de diccionario o de proveedores están condicionados por las opciones de prueba. Los casos de actualización con `ProductionUpgradeTest` requieren un fixture explícito y se ejecutan con un emulador de prueba. Elegir pruebas instrumentadas dirigidas por cambio para localizar fallos.

El APK Debug usa la firma de desarrollo y se genera en `app/build/outputs/apk/debug/WordLoop-v1.3.3-debug.apk`. El nombre toma `versionName` y variante de Gradle. La primera descarga de dependencias puede necesitar internet. Debug no exige API keys, `google-services.json` ni claves de publicación. Release firmado requiere una clave compatible mantenida fuera del repositorio. Conservar el identificador y la firma para actualizar una instalación en uso. Exportar una copia DVC antes de probar una actualización importante. La versión visible y el código se editan en `app/build.gradle.kts`.

## 11. Próximos pasos priorizados

1. **Verificar en hardware.** Probar en el Galaxy S25 las propuestas Nano y la regeneración de IPA con *record*, *lead* y una expresión sin IPA. Verificar respaldo, actualización, IPA e historial. En un dispositivo sin Nano, verificar TalkBack, edición y guardado manual.
2. **Medir y mejorar la latencia del editor.** Separar descarga, cola e inferencia. Probar una cola Nano con prioridad para traducción y un prompt corto para ejemplos. Medir antes de adoptar reutilización o precarga.
3. **Aumentar precisión contextual.** Construir casos reproducibles de sentidos ambiguos, variantes regionales y errores de extracción. Mantener fuente y elección explícita en las propuestas.
4. **Mantener la entrega pública reproducible.** Antes de distribuir binarios, verificar Debug y Release, firma, arranque, actualización y restricciones de los proveedores. Mantener credenciales, copias y vocabulario personal fuera del árbol publicado.
