CREATE TABLE caja_conteo_apertura (
    id_caja bigint NOT NULL REFERENCES cajas(id),
    cantidad integer NOT NULL,
    denominacion integer NOT NULL
);

ALTER TABLE cajas ADD COLUMN cambio_apertura numeric(38,2);
