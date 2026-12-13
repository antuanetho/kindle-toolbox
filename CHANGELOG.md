# Changelog

Todas las versiones notables de este proyecto. Formato basado en
[Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/) y
[Versionado Semántico](https://semver.org/lang/es/).

## [0.1.0] - 2026-12-13

Primera versión instalable. Fase 0 + 1: todo local, sin red.

### Agregado

- Estructura de plugin `toolbox.koplugin` con menú en **Herramientas → Toolbox**.
- Registro automático de herramientas: cada `.lua` en `toolbox/herramientas/`
  se descubre sola, se valida y se ordena por `orden`.
- Herramienta **Reloj**: pantalla completa, refresco parcial cada minuto.
- Herramienta **Notas**: crear, leer y borrar notas en texto plano.
- Herramienta **Sistema**: modelo, pantalla, batería, almacenamiento,
  memoria y dirección IP.
- Panel **Acerca de** con rutas y capacidades detectadas del dispositivo.
- `Almacen`: rutas portables y archivos, sin `/mnt/us` hardcodeado.
- Scripts de empaquetado (`build.sh`, `build.ps1`).
- Integración continua con `luacheck`.

### Notas

- Probado solamente en Kindle Basic 2024 (11.ª gen). El resto de los
  dispositivos usa las mismas APIs abstractas de KOReader, pero falta
  confirmación en hardware.
- El reloj se apaga si el dispositivo se suspende. Es intencional.
