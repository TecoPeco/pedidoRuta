# Arquitectura del Proyecto: PedidoRuta

## 1. Visión general

**PedidoRuta** es una aplicación móvil Android diseñada para comerciales de campo, cuyo objetivo es estandarizar la creación y envío de pedidos desde el cliente hacia la oficina central.

La aplicación sustituye el envío informal de pedidos por WhatsApp, asegurando:
- Nombres de productos correctos (según BD)
- Precios coherentes (incluyendo tarifas especiales)
- Formato homogéneo del pedido
- Reducción de errores operativos

---

## 2. Usuarios y entorno

### Usuarios
- Comerciales de ruta (Norte, Sur)
- Usuario especial: "Jefe" (acceso global)

### Dispositivos
- Android (móvil principalmente)

### Modo de operación
- 100% OFFLINE (sin API actualmente)

---

## 3. Alcance funcional

### Funcionalidades actuales
- Creación de pedidos
- Gestión de pedidos (borrador / enviado)
- Catálogo de productos
- Productos frecuentes por cliente
- Exportación e importación de datos (CSV / JSON)
- Envío de pedido por WhatsApp (texto estructurado)
- Copias de seguridad
- Resumen de actividad del comercial

### Funcionalidades futuras
- Aplicación de tarifas especiales por sede
- Facturas pendientes
- Exportación automática a ERP
- Sistema de usuarios y permisos
- Integración con API/backend

---

## 4. Flujo principal


Login →
Importar datos →
Seleccionar cliente/sede →
Crear pedido →
Añadir productos →
Aplicar precios →
Generar resumen →
Enviar WhatsApp →
Guardar como enviado →
Volver al menú


---

## 5. Modelo de datos

### Cliente
- Nombre fiscal
- NIF

### Sede (Nombre comercial)
- Nombre comercial
- Dirección
- Pertenece a un único cliente

### Relación
- 1 Cliente → N Sedes
- 1 Sede → 1 Cliente

---

## 6. Productos

### Datos mínimos
- Código
- Nombre
- Formato
- PVP base (price_origin)

### Conceptos clave
- `price_origin`: precio base del producto
- `applied_price`: precio aplicado en el pedido

---

## 7. Sistema de precios

### Jerarquía

Precio Sede > Precio Cliente > Tarifa General > Precio Base


### Reglas
- Las tarifas pueden tener fecha de caducidad
- Si expira → usar siguiente nivel
- No se inventan precios
- Los precios vienen de datos importados

### Modificación manual
- Permitida
- Solo afecta a esa línea del pedido
- No modifica tarifas
- Debe quedar reflejado (visual + WhatsApp)

---

## 8. Pedido

### Datos mínimos
- Sede
- Comercial
- Ruta
- Productos
- Cantidades
- Precio aplicado
- Total
- Observaciones

### Líneas de pedido
- Producto
- Cantidad (entero)
- Precio
- Subtotal

### Reglas
- No duplicar productos (se agrupan)
- Permite línea libre (producto fuera de catálogo)

---

## 9. Estados del pedido

- **Borrador**
  - Editable
  - Eliminable

- **Enviado**
  - No editable
  - No eliminable
  - Se puede duplicar

- **(Futuro)** Cancelado
  - No computa en resumen

### Cambio de estado
- Automático al enviar por WhatsApp

---

## 10. Pantallas principales

1. Login / Licencia  
2. Menú principal  
   - Nuevo pedido  
   - Pedidos (histórico)  
   - Resumen  
   - Ajustes  

3. Flujo pedido:
   - Selección cliente/sede
   - Edición pedido
   - Catálogo
   - Resumen

---

## 11. Datos y almacenamiento

### Tecnología
- Kotlin
- Room (SQLite)
- Coroutines
- RecyclerView

### Datos almacenados
- Clientes
- Sedes
- Productos
- Tarifas
- Pedidos

### Origen de datos
- ERP → CSV → importación manual

### Sincronización
- No existe actualmente
- Todo es local

---

## 12. Exportación e integración

### Actual
- Envío por WhatsApp (texto)
- Exportación CSV / JSON

### Futuro
- Generación de archivo para ERP
- Envío automático a backend

---

## 13. Reglas críticas de negocio

1. Un pedido no puede existir sin cliente/sede
2. Una sede pertenece a un único cliente
3. Un cliente puede tener múltiples sedes
4. No se inventan precios
5. El precio aplicado queda congelado en el pedido
6. Modificaciones de precio no afectan a tarifas
7. Búsqueda debe funcionar por nombre fiscal y comercial
8. El envío marca el pedido como enviado
9. Los pedidos enviados no se eliminan
10. La app debe funcionar completamente offline

---

## 14. Seguridad

- Datos sensibles:
  - Clientes
  - Tarifas
  - Precios

- No subir:
  - Bases de datos reales
  - Archivos de clientes
  - Configuración sensible

---

## 15. Limitaciones actuales

- Sin API
- Sin sincronización
- Sin control de usuarios avanzado
- Sin facturación integrada
- Sin stock

---

## 16. Visión futura

PedidoRuta evolucionará hacia:

- CRM comercial completo
- Sincronización con backend
- Integración directa con ERP
- Control de cobros
- Automatización total de pedidos
- Sistema multiusuario con roles

---

## 17. Principios de diseño

- Offline-first
- Simplicidad para el comercial
- Velocidad en calle
- Evitar errores humanos
- Datos coherentes con ERP
- Escalable hacia backend futuro