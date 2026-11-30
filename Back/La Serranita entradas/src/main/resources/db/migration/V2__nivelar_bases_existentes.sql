-- Saca lo que ddl-auto=update dejaba de más: CHECK de enums y columnas obligatorias que ya no lo son.
-- También nivela las bases locales, que pueden estar más atrasadas que producción.

ALTER TABLE vouchers ADD COLUMN IF NOT EXISTS titular varchar(120);
ALTER TABLE facturas DROP CONSTRAINT IF EXISTS uk_factura_compra;

-- CHECK de enums: Hibernate los creaba con los valores de ese momento y no los actualizaba.
DO $$
DECLARE r record;
BEGIN
    FOR r IN
        SELECT conrelid::regclass AS tabla, conname
        FROM pg_constraint
        WHERE contype = 'c'
          AND connamespace = current_schema()::regnamespace
          AND conrelid <> 0
          AND pg_get_constraintdef(oid) LIKE '%ANY%ARRAY%'
    LOOP
        EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I', r.tabla, r.conname);
    END LOOP;
END $$;

-- Columnas que quedaron obligatorias y ya no lo son: al lado de cada tabla, las que sí lo son.
DO $$
DECLARE r record;
BEGIN
    FOR r IN
        SELECT c.table_name, c.column_name
        FROM information_schema.columns c
        JOIN (VALUES
            ('ajuste_caja_compras', '{id_ajuste}'),
            ('ajuste_caja_lineas', '{id_ajuste,id_tipo_entrada}'),
            ('ajustes_caja', '{cantidad_ventas,fecha,fecha_creacion,fecha_modificacion,id,id_caja,monto,usuario_creacion,usuario_modificacion}'),
            ('alertas_estado', '{clave,en_alerta}'),
            ('articulos_varios', '{activo,fecha_creacion,fecha_modificacion,id,nombre,usuario_creacion,usuario_modificacion}'),
            ('auditoria', '{accion,descripcion,fecha,id,resultado}'),
            ('caja_conteo_efectivo', '{cantidad,denominacion,id_caja}'),
            ('cajas', '{fecha_apertura,fecha_creacion,fecha_modificacion,id,id_usuario,monto_inicial,usuario_creacion,usuario_modificacion}'),
            ('cierres_posnet', '{fecha,fecha_creacion,fecha_modificacion,id,id_caja,monto,usuario_creacion,usuario_modificacion}'),
            ('clientes', '{fecha_creacion,fecha_modificacion,id,nombre,usuario_creacion,usuario_modificacion}'),
            ('cobros_point', '{clave_idempotencia,estado,fecha_creacion,fecha_modificacion,forma_pago,id,id_caja,monto,posnet,terminal_id,usuario_creacion,usuario_modificacion,version}'),
            ('compras', '{codigo_reserva,descuento_aplicado,estado,fecha_creacion,fecha_modificacion,forma_pago,id,monto_total,usuario_creacion,usuario_modificacion}'),
            ('compras_detalle', '{cantidad,fecha_creacion,fecha_modificacion,id,id_compra,usuario_creacion,usuario_modificacion}'),
            ('configuracion_parque', '{factura_efectivo,factura_qr,factura_tarjeta,fecha_creacion,fecha_modificacion,hora_apertura,hora_cierre,id,minutos_limite_compra,usuario_creacion,usuario_modificacion}'),
            ('correcciones_venta', '{antes,fecha,id,id_caja,id_compra,tipo,usuario}'),
            ('cupon_tipos_entrada', '{cupon_id}'),
            ('cupones', '{activo,aplica_por,codigo,fecha_creacion,fecha_modificacion,id,usos_actuales,usuario_creacion,usuario_modificacion}'),
            ('descuentos_efectivo', '{cantidad_pases,id,id_tipo_entrada,precio_promocional_total}'),
            ('dias_apertura', '{abierto,fecha,fecha_creacion,fecha_modificacion,id,usuario_creacion,usuario_modificacion}'),
            ('eventos_pago', '{fecha,id,id_compra,tipo}'),
            ('facturas', '{anulacion_pedida,concepto,destino,estado,fecha_creacion,fecha_modificacion,id,importe_iva,importe_neto,importe_total,intentos,punto_venta,tipo_comprobante,usuario_creacion,usuario_modificacion}'),
            ('familias_cupones', '{fecha_creacion,fecha_modificacion,id,nombre,prefijo,usuario_creacion,usuario_modificacion}'),
            ('incidentes', '{area,cantidad,firma,id,nivel,primera_vez,resuelto,ultima_vez}'),
            ('ingresos_entradas', '{cantidad,fecha,fecha_creacion,fecha_modificacion,id,id_caja,tipo,usuario_creacion,usuario_modificacion}'),
            ('modulos_sistema', '{activo,codigo,fecha_creacion,fecha_modificacion,usuario_creacion,usuario_modificacion}'),
            ('notificaciones_vistas', '{ref_id,tipo,usuario_id,visto_en}'),
            ('operaciones_rechazadas', '{fecha_creacion,fecha_modificacion,id,motivo,payload,resuelto,tipo_operacion,usuario_creacion,usuario_modificacion}'),
            ('promociones', '{activo,fecha_creacion,fecha_modificacion,id,nombre,usuario_creacion,usuario_modificacion}'),
            ('retiros_caja', '{fecha,fecha_creacion,fecha_modificacion,id,id_caja,monto,motivo,tipo,usuario_creacion,usuario_modificacion}'),
            ('terminales_point', '{fecha_creacion,fecha_modificacion,habilitado,id,nombre,usuario_creacion,usuario_modificacion}'),
            ('terminales_pos', '{con_error,id,pendientes,ultima_vez}'),
            ('tickets_acceso_arca', '{certificado,servicio,sign,token,vence}'),
            ('tipos_entrada', '{activo,fecha_creacion,fecha_modificacion,id,nombre,obligatorio,precio,tipo,usuario_creacion,usuario_modificacion}'),
            ('trabajos_impresion', '{estado,fecha_creacion,fecha_modificacion,id,impresora,usuario_creacion,usuario_modificacion}'),
            ('usuarios', '{activo,apellido,fecha_creacion,fecha_modificacion,id,nombre,password,rol,username,usuario_creacion,usuario_modificacion}'),
            ('vouchers', '{anulado,codigo,descripcion,fecha_creacion,fecha_emision,fecha_modificacion,id,tipo,usuario_creacion,usuario_modificacion}')
        ) AS esperado (tabla, obligatorias) ON esperado.tabla = c.table_name
        WHERE c.table_schema = current_schema()
          AND c.is_nullable = 'NO'
          AND c.column_name <> ALL (esperado.obligatorias::text[])
    LOOP
        EXECUTE format('ALTER TABLE %I ALTER COLUMN %I DROP NOT NULL', r.table_name, r.column_name);
    END LOOP;
END $$;
