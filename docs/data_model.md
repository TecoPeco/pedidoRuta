# Modelo de Datos — PedidoRuta

## 1. Visión general

El modelo de datos de PedidoRuta está diseñado bajo un enfoque **offline-first**, donde toda la información reside en el dispositivo y se sincroniza manualmente mediante importaciones/exportaciones.

La base de datos se implementa con **Room (SQLite)**.

---

## 2. Entidades principales

### 2.1 Cliente

Representa la entidad fiscal.

Campos:
- id (PK)
- nombre_fiscal
- nif

Relaciones:
- 1 Cliente → N Sedes

---

### 2.2 Sede

Representa el punto físico (nombre comercial).

Campos:
- id (PK)
- cliente_id (FK)
- nombre_comercial
- direccion
- ruta (Norte / Sur / Jefe)

Relaciones:
- N Sedes → 1 Cliente

---

### 2.3 Producto

Campos:
- id (PK)
- codigo
- nombre
- formato
- pvp_base (price_origin)
- activo (boolean)

---

### 2.4 TarifaEspecial

Condiciones comerciales específicas.

Campos:
- id (PK)
- sede_id (FK, opcional)
- cliente_id (FK, opcional)
- producto_id (FK)
- precio_especial
- fecha_inicio
- fecha_fin

Reglas:
- Puede aplicar a sede o cliente
- Prioridad: sede > cliente

---

### 2.5 Pedido

Campos:
- id (PK)
- numero_pedido
- sede_id (FK)
- cliente_id (FK)
- comercial
- ruta
- estado (BORRADOR / ENVIADO / CANCELADO)
- total
- observaciones
- fecha_creacion
- fecha_envio

Relaciones:
- 1 Pedido → N Líneas

---

### 2.6 LineaPedido

Campos:
- id (PK)
- pedido_id (FK)
- producto_id (FK, opcional si es línea libre)
- nombre_libre (nullable)
- cantidad (int)
- precio_unitario (applied_price)
- subtotal
- precio_modificado (boolean)

Reglas:
- Si producto_id es null → línea libre
- subtotal = cantidad * precio_unitario

---

### 2.7 ProductoFrecuente

Generado automáticamente.

Campos:
- id (PK)
- sede_id (FK)
- producto_id (FK)
- frecuencia
- ultima_fecha

---

## 3. Relaciones clave


Cliente (1) ─── (N) Sede
Sede (1) ─── (N) Pedido
Pedido (1) ─── (N) LineaPedido
Producto (1) ─── (N) LineaPedido
Producto (1) ─── (N) TarifaEspecial


---

## 4. Lógica de precios

### Cálculo de precio aplicado

Buscar tarifa especial por sede
Si no existe → buscar por cliente
Si no existe → usar pvp_base

Condiciones:
- Validar fecha de vigencia
- No inventar precios
- El precio aplicado se guarda en la línea

---

## 5. Estados del pedido

| Estado     | Editable | Eliminable | Visible |
|------------|---------|------------|--------|
| BORRADOR   | Sí      | Sí         | Sí     |
| ENVIADO    | No      | No         | Sí     |
| CANCELADO  | No      | No         | Sí     |

---

## 6. Persistencia

### Almacenamiento local
- SQLite (Room)

### Importación
- CSV (clientes, productos, tarifas)

### Exportación
- JSON (pedidos)
- CSV (pedidos y líneas)

---

## 7. Consideraciones futuras

- Añadir entidad Factura
- Añadir entidad Usuario
- Añadir sincronización con backend
- Añadir control de conflictos

---

## 8. Reglas de integridad

- Una sede siempre pertenece a un cliente
- Un pedido siempre tiene sede
- No hay pedidos sin líneas
- No se permiten precios nulos
- Las tarifas deben tener vigencia válida