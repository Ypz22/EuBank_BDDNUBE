-- =====================================================================
-- EurekaBank Mashup: agencias (mapa + rutas) y pagos con código QR.
-- Base compartida por SOAP Java y REST Java.
--
-- Ejecutar conectado a la base eurekabank, después de 01 y 02.
-- Es idempotente: se puede ejecutar varias veces sin duplicar datos.
--
-- QR de prueba (el QR contiene EUREKABANK|PAY|<token>):
--   Supermercado Los Andes (dólares) ACTIVO   : 3f1c9a2e-5b7d-4e8a-9c6f-1a2b3c4d5e6f
--   Supermercado Los Andes (dólares) INACTIVO : 00000000-0000-4000-8000-000000000001
--   Supermercado Los Andes (dólares) EXPIRADO : 00000000-0000-4000-8000-000000000002
--   Farmacia Central (soles)         ACTIVO   : b7e4c2d1-8a9f-4e3b-9c5d-2f6a7b8c9d0e
-- =====================================================================

SET NAMES utf8mb4;

-- ---------------------------------------------------------------------
-- AGENCIA: ubicación de las agencias para el mapa (Leaflet + OSRM).
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS Agencia (
	chr_agencodigo       CHAR(6) NOT NULL,
	vch_agennombre       VARCHAR(100) NOT NULL,
	vch_agendireccion    VARCHAR(200) NOT NULL,
	vch_agenciudad       VARCHAR(80) NOT NULL,
	vch_agentelefono     VARCHAR(20) NULL,
	vch_agenhorario      VARCHAR(150) NULL,
	vch_agenservicios    VARCHAR(300) NULL,
	dec_agenlatitud      DECIMAL(10,7) NOT NULL,
	dec_agenlongitud     DECIMAL(10,7) NOT NULL,
	vch_agenestado       VARCHAR(15) DEFAULT 'ACTIVO' NOT NULL,
	CONSTRAINT PK_Agencia PRIMARY KEY (chr_agencodigo),
	CONSTRAINT chk_agencia_vch_agenestado CHECK (vch_agenestado IN ('ACTIVO', 'INACTIVO'))
) ENGINE = INNODB;

-- ---------------------------------------------------------------------
-- ESTABLECIMIENTO: comercio que recibe pagos en su cuenta receptora.
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS Establecimiento (
	chr_estacodigo       CHAR(5) NOT NULL,
	vch_estanombre       VARCHAR(120) NOT NULL,
	chr_estaruc          CHAR(13) NOT NULL,
	vch_estadireccion    VARCHAR(200) NULL,
	chr_cuencodigo       CHAR(8) NOT NULL,
	vch_estaestado       VARCHAR(15) DEFAULT 'ACTIVO' NOT NULL,
	CONSTRAINT PK_Establecimiento PRIMARY KEY (chr_estacodigo),
	CONSTRAINT uq_establecimiento_ruc UNIQUE (chr_estaruc),
	CONSTRAINT uq_establecimiento_cuenta UNIQUE (chr_cuencodigo),
	CONSTRAINT chk_establecimiento_estado CHECK (vch_estaestado IN ('ACTIVO', 'INACTIVO')),
	CONSTRAINT fk_establecimiento_cuenta FOREIGN KEY (chr_cuencodigo) REFERENCES Cuenta (chr_cuencodigo)
) ENGINE = INNODB;

-- ---------------------------------------------------------------------
-- CODIGOQR: el QR solo lleva un token aleatorio, nunca números de cuenta.
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS CodigoQR (
	int_qrcodigo         INTEGER NOT NULL AUTO_INCREMENT,
	chr_estacodigo       CHAR(5) NOT NULL,
	vch_qrtoken          VARCHAR(36) NOT NULL,
	vch_qrestado         VARCHAR(15) DEFAULT 'ACTIVO' NOT NULL,
	dtt_qrcreacion       DATETIME DEFAULT CURRENT_TIMESTAMP NOT NULL,
	dtt_qrexpiracion     DATETIME NULL,
	CONSTRAINT PK_CodigoQR PRIMARY KEY (int_qrcodigo),
	CONSTRAINT uq_codigoqr_token UNIQUE (vch_qrtoken),
	CONSTRAINT chk_codigoqr_estado CHECK (vch_qrestado IN ('ACTIVO', 'INACTIVO')),
	CONSTRAINT fk_codigoqr_establecimiento FOREIGN KEY (chr_estacodigo) REFERENCES Establecimiento (chr_estacodigo)
) ENGINE = INNODB;

-- ---------------------------------------------------------------------
-- PAGOQR: vch_pagoclave (UNIQUE) impide procesar dos veces el mismo pago.
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS PagoQR (
	int_pagocodigo       INTEGER NOT NULL AUTO_INCREMENT,
	vch_pagoreferencia   VARCHAR(50) NOT NULL,
	chr_cuencodigo       CHAR(8) NOT NULL,
	chr_estacodigo       CHAR(5) NOT NULL,
	int_qrcodigo         INTEGER NOT NULL,
	dec_pagoimporte      DECIMAL(12,2) NOT NULL,
	chr_monecodigo       CHAR(2) NOT NULL,
	vch_pagoestado       VARCHAR(15) DEFAULT 'CONFIRMADO' NOT NULL,
	vch_pagoclave        VARCHAR(64) NOT NULL,
	dtt_pagofecha        DATETIME DEFAULT CURRENT_TIMESTAMP NOT NULL,
	chr_emplcodigo       CHAR(4) NOT NULL,
	CONSTRAINT PK_PagoQR PRIMARY KEY (int_pagocodigo),
	CONSTRAINT uq_pagoqr_referencia UNIQUE (vch_pagoreferencia),
	CONSTRAINT uq_pagoqr_clave UNIQUE (vch_pagoclave),
	CONSTRAINT chk_pagoqr_importe CHECK (dec_pagoimporte > 0),
	KEY idx_pagoqr_cuenta (chr_cuencodigo),
	CONSTRAINT fk_pagoqr_cuenta FOREIGN KEY (chr_cuencodigo) REFERENCES Cuenta (chr_cuencodigo),
	CONSTRAINT fk_pagoqr_establecimiento FOREIGN KEY (chr_estacodigo) REFERENCES Establecimiento (chr_estacodigo),
	CONSTRAINT fk_pagoqr_codigoqr FOREIGN KEY (int_qrcodigo) REFERENCES CodigoQR (int_qrcodigo),
	CONSTRAINT fk_pagoqr_moneda FOREIGN KEY (chr_monecodigo) REFERENCES Moneda (chr_monecodigo),
	CONSTRAINT fk_pagoqr_empleado FOREIGN KEY (chr_emplcodigo) REFERENCES Empleado (chr_emplcodigo)
) ENGINE = INNODB;

-- =====================================================================
-- Datos de prueba
-- =====================================================================

-- Agencias ilustrativas en Quito (no son sucursales reales).
INSERT IGNORE INTO Agencia
(chr_agencodigo, vch_agennombre, vch_agendireccion, vch_agenciudad, vch_agentelefono,
 vch_agenhorario, vch_agenservicios, dec_agenlatitud, dec_agenlongitud, vch_agenestado)
VALUES
('AGE001', 'Agencia EurekaBank Centro', 'Centro histórico de Quito', 'Quito', '022345678',
 'Lunes a viernes 09:00-17:00', 'Cajeros, depósitos, retiros, créditos', -0.2201640, -78.5123270, 'ACTIVO'),
('AGE002', 'Agencia EurekaBank Norte', 'Sector norte de Quito', 'Quito', '022345679',
 'Lunes a viernes 09:00-17:00', 'Cajeros, depósitos, retiros, atención al cliente', -0.1518200, -78.4841200, 'ACTIVO'),
('AGE003', 'Agencia EurekaBank Valle', 'Valle de Los Chillos', 'Quito', '022345680',
 'Lunes a viernes 09:00-17:00', 'Cajeros, depósitos, retiros, créditos', -0.2920000, -78.4590000, 'ACTIVO'),
('AGE004', 'Agencia EurekaBank Cumbayá', 'Parroquia de Cumbayá', 'Quito', '022345681',
 'Lunes a viernes 09:00-17:00, sábados 09:00-13:00', 'Cajeros, depósitos, retiros', -0.2010000, -78.4320000, 'ACTIVO'),
('AGE005', 'Agencia EurekaBank Sur', 'Sector Quitumbe, sur de Quito', 'Quito', '022345682',
 'Lunes a viernes 09:00-17:00', 'Cajeros, depósitos, retiros, créditos, atención al cliente', -0.2905000, -78.5480000, 'ACTIVO'),
-- Casos de prueba: inactiva (no aparece) y con coordenadas fuera de rango (se descarta).
('AGE900', 'Agencia EurekaBank Cerrada', 'Agencia cerrada temporalmente', 'Quito', NULL,
 NULL, NULL, -0.1806530, -78.4678340, 'INACTIVO'),
('AGE901', 'Agencia con coordenadas erróneas', 'Registro de prueba', 'Quito', NULL,
 NULL, NULL, 123.4567890, -78.4678340, 'ACTIVO');

-- Titulares de las cuentas de los comercios.
INSERT IGNORE INTO Cliente
(chr_cliecodigo, vch_cliepaterno, vch_cliematerno, vch_clienombre, chr_cliedni,
 vch_clieciudad, vch_cliedireccion, vch_clietelefono, vch_clieemail)
VALUES
('00901', 'LOS ANDES', 'S.A.', 'SUPERMERCADO', '20999001', 'QUITO',
 'Av. Principal y Calle Central', '022345678', 'pagos@losandes.example'),
('00902', 'CENTRAL', 'CIA. LTDA.', 'FARMACIA', '20999002', 'QUITO',
 'Av. Amazonas y Naciones Unidas', '022345699', 'pagos@farmaciacentral.example');

-- Cuentas receptoras: una en dólares (02) y otra en soles (01).
INSERT IGNORE INTO Cuenta
(chr_cuencodigo, chr_monecodigo, chr_sucucodigo, chr_emplcreacuenta, chr_cliecodigo,
 dec_cuensaldo, dtt_cuenfechacreacion, vch_cuenestado, int_cuencontmov, chr_cuenclave)
VALUES
('00900001', '02', '001', '0001', '00901', 500.00, CURDATE(), 'ACTIVO', 1, '123456'),
('00900002', '01', '001', '0001', '00902', 500.00, CURDATE(), 'ACTIVO', 1, '123456');

-- Movimiento de apertura, para que el saldo coincida con el historial.
INSERT INTO Movimiento
(chr_cuencodigo, int_movinumero, dtt_movifecha, chr_emplcodigo, chr_tipocodigo, dec_moviimporte, chr_cuenreferencia)
SELECT c.chr_cuencodigo, 1, CURDATE(), '0001', '001', 500.00, NULL
FROM Cuenta c
WHERE c.chr_cuencodigo IN ('00900001', '00900002')
  AND NOT EXISTS (SELECT 1 FROM Movimiento m WHERE m.chr_cuencodigo = c.chr_cuencodigo);

INSERT IGNORE INTO Establecimiento
(chr_estacodigo, vch_estanombre, chr_estaruc, vch_estadireccion, chr_cuencodigo, vch_estaestado)
VALUES
('E0001', 'Supermercado Los Andes', '1799999999001', 'Av. Principal y Calle Central', '00900001', 'ACTIVO'),
('E0002', 'Farmacia Central', '1799999999002', 'Av. Amazonas y Naciones Unidas', '00900002', 'ACTIVO');

INSERT IGNORE INTO CodigoQR (chr_estacodigo, vch_qrtoken, vch_qrestado, dtt_qrexpiracion)
VALUES
('E0001', '3f1c9a2e-5b7d-4e8a-9c6f-1a2b3c4d5e6f', 'ACTIVO', NULL),
('E0001', '00000000-0000-4000-8000-000000000001', 'INACTIVO', NULL),
('E0001', '00000000-0000-4000-8000-000000000002', 'ACTIVO', '2025-01-01 00:00:00'),
('E0002', 'b7e4c2d1-8a9f-4e3b-9c5d-2f6a7b8c9d0e', 'ACTIVO', NULL);
