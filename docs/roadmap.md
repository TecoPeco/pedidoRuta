# Roadmap — PedidoRuta

## Fase 0 — Estado actual (Base funcional)

### ✔ Ya implementado
- Creación de pedidos
- Gestión de borradores y enviados
- Catálogo de productos
- Productos frecuentes
- Envío por WhatsApp
- Importación CSV
- Exportación básica
- Resumen por comercial
- Sistema de licencia

### ⚠ Limitaciones
- Sin API
- Sin sincronización
- Sin facturación
- Sin stock
- Sin control de usuarios

---

## Fase 1 — Estabilización (Corto plazo)

### Objetivo
Eliminar errores y consolidar lógica de negocio.

### Tareas
- Implementar correctamente tarifas por sede
- Control de fechas en tarifas
- Validaciones:
  - No permitir pedido sin sede
  - No permitir precios nulos
- Marcar visualmente precios modificados
- Mejorar búsqueda cliente/sede
- Permitir búsqueda por nombre comercial

---

## Fase 2 — Mejora operativa (Medio plazo)

### Objetivo
Mejorar productividad del comercial

### Tareas
- Facturas pendientes por cliente
- Indicador de deuda
- Mejora de productos frecuentes
- Plantillas de pedido
- Optimización de UX (menos clics)
- Mejora del resumen

---

## Fase 3 — Integración con ERP

### Objetivo
Eliminar trabajo manual en oficina

### Tareas
- Generar archivo JSON estándar
- Definir estructura de integración
- Automatizar carga en ERP
- Validación de datos antes de exportar

---

## Fase 4 — Backend + Sincronización

### Objetivo
Pasar de offline a sistema híbrido

### Tareas
- Crear API REST
- Sincronización automática:
  - clientes
  - productos
  - tarifas
  - pedidos
- Resolución de conflictos
- Sistema de colas offline

---

## Fase 5 — Sistema de usuarios

### Objetivo
Control real de accesos

### Tareas
- Login por usuario
- Roles:
  - Comercial
  - Supervisor
  - Admin
- Restricción por rutas
- Auditoría de acciones

---

## Fase 6 — Evolución a CRM

### Objetivo
Convertir PedidoRuta en herramienta estratégica

### Tareas
- Historial completo cliente
- Análisis de ventas
- KPIs comerciales
- Alertas inteligentes
- Recomendaciones automáticas
- Dashboard avanzado

---

## Fase 7 — Automatización completa

### Objetivo
Sistema autónomo

### Tareas
- Integración total con ERP
- Sincronización en tiempo real
- Copias automáticas
- Notificaciones
- Integración con otros sistemas

---

## Prioridades actuales

1. Tarifas especiales bien implementadas
2. Búsqueda cliente/sede correcta
3. Generación de archivo para ERP
4. Mejora UX en creación de pedidos

---

## Riesgos

- Datos incorrectos desde ERP
- Falta de sincronización
- Uso offline prolongado
- Errores en precios

---

## Principios de desarrollo

- No romper reglas de negocio
- Priorizar simplicidad
- Evitar lógica duplicada
- Preparar para backend futuro