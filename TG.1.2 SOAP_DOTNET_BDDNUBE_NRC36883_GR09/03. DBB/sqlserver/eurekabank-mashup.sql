-- =====================================================================
-- EurekaBank Mashup: agencias (mapa + rutas) y pagos con código QR.
-- Base compartida por SOAP .NET y REST .NET (SQL Server).
--
-- Ejecutar conectado a la base EurekaBank, después de eurekabank.sql:
--   sqlcmd -S localhost -E -C -b -d EurekaBank -i "eurekabank-mashup.sql"
-- Es idempotente: se puede ejecutar varias veces sin duplicar datos.
--
-- QR de prueba (el QR contiene EUREKABANK|PAY|<token>):
--   Supermercado Los Andes (dólares) ACTIVO   : 3f1c9a2e-5b7d-4e8a-9c6f-1a2b3c4d5e6f
--   Supermercado Los Andes (dólares) INACTIVO : 00000000-0000-4000-8000-000000000001
--   Supermercado Los Andes (dólares) EXPIRADO : 00000000-0000-4000-8000-000000000002
--   Farmacia Central (soles)         ACTIVO   : b7e4c2d1-8a9f-4e3b-9c5d-2f6a7b8c9d0e
-- =====================================================================
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
GO

IF OBJECT_ID(N'dbo.Agencia', N'U') IS NULL
BEGIN
CREATE TABLE dbo.Agencia (
	chr_agencodigo       CHAR(6) NOT NULL,
	vch_agennombre       NVARCHAR(100) NOT NULL,
	vch_agendireccion    NVARCHAR(200) NOT NULL,
	vch_agenciudad       NVARCHAR(80) NOT NULL,
	vch_agentelefono     VARCHAR(20) NULL,
	vch_agenhorario      NVARCHAR(150) NULL,
	vch_agenservicios    NVARCHAR(300) NULL,
	dec_agenlatitud      DECIMAL(10,7) NOT NULL,
	dec_agenlongitud     DECIMAL(10,7) NOT NULL,
	vch_agenestado       VARCHAR(15) NOT NULL CONSTRAINT DF_Agencia_estado DEFAULT 'ACTIVO',
	CONSTRAINT PK_Agencia PRIMARY KEY (chr_agencodigo),
	CONSTRAINT chk_agencia_vch_agenestado CHECK (vch_agenestado IN ('ACTIVO', 'INACTIVO'))
);
END;
GO

IF OBJECT_ID(N'dbo.Establecimiento', N'U') IS NULL
BEGIN
CREATE TABLE dbo.Establecimiento (
	chr_estacodigo       CHAR(5) NOT NULL,
	vch_estanombre       NVARCHAR(120) NOT NULL,
	chr_estaruc          CHAR(13) NOT NULL,
	vch_estadireccion    NVARCHAR(200) NULL,
	chr_cuencodigo       CHAR(8) NOT NULL,
	vch_estaestado       VARCHAR(15) NOT NULL CONSTRAINT DF_Establecimiento_estado DEFAULT 'ACTIVO',
	CONSTRAINT PK_Establecimiento PRIMARY KEY (chr_estacodigo),
	CONSTRAINT uq_establecimiento_ruc UNIQUE (chr_estaruc),
	CONSTRAINT uq_establecimiento_cuenta UNIQUE (chr_cuencodigo),
	CONSTRAINT chk_establecimiento_estado CHECK (vch_estaestado IN ('ACTIVO', 'INACTIVO')),
	CONSTRAINT fk_establecimiento_cuenta FOREIGN KEY (chr_cuencodigo) REFERENCES dbo.Cuenta (chr_cuencodigo)
);
END;
GO

IF OBJECT_ID(N'dbo.CodigoQR', N'U') IS NULL
BEGIN
CREATE TABLE dbo.CodigoQR (
	int_qrcodigo         INT IDENTITY(1,1) NOT NULL,
	chr_estacodigo       CHAR(5) NOT NULL,
	vch_qrtoken          VARCHAR(36) NOT NULL,
	vch_qrestado         VARCHAR(15) NOT NULL CONSTRAINT DF_CodigoQR_estado DEFAULT 'ACTIVO',
	dtt_qrcreacion       DATETIME2(0) NOT NULL CONSTRAINT DF_CodigoQR_creacion DEFAULT SYSDATETIME(),
	dtt_qrexpiracion     DATETIME2(0) NULL,
	CONSTRAINT PK_CodigoQR PRIMARY KEY (int_qrcodigo),
	CONSTRAINT uq_codigoqr_token UNIQUE (vch_qrtoken),
	CONSTRAINT chk_codigoqr_estado CHECK (vch_qrestado IN ('ACTIVO', 'INACTIVO')),
	CONSTRAINT fk_codigoqr_establecimiento FOREIGN KEY (chr_estacodigo) REFERENCES dbo.Establecimiento (chr_estacodigo)
);
END;
GO

IF OBJECT_ID(N'dbo.PagoQR', N'U') IS NULL
BEGIN
CREATE TABLE dbo.PagoQR (
	int_pagocodigo       INT IDENTITY(1,1) NOT NULL,
	vch_pagoreferencia   VARCHAR(50) NOT NULL,
	chr_cuencodigo       CHAR(8) NOT NULL,
	chr_estacodigo       CHAR(5) NOT NULL,
	int_qrcodigo         INT NOT NULL,
	dec_pagoimporte      DECIMAL(12,2) NOT NULL,
	chr_monecodigo       CHAR(2) NOT NULL,
	vch_pagoestado       VARCHAR(15) NOT NULL CONSTRAINT DF_PagoQR_estado DEFAULT 'CONFIRMADO',
	vch_pagoclave        VARCHAR(64) NOT NULL,
	dtt_pagofecha        DATETIME2(0) NOT NULL CONSTRAINT DF_PagoQR_fecha DEFAULT SYSDATETIME(),
	chr_emplcodigo       CHAR(4) NOT NULL,
	CONSTRAINT PK_PagoQR PRIMARY KEY (int_pagocodigo),
	CONSTRAINT uq_pagoqr_referencia UNIQUE (vch_pagoreferencia),
	CONSTRAINT uq_pagoqr_clave UNIQUE (vch_pagoclave),
	CONSTRAINT chk_pagoqr_importe CHECK (dec_pagoimporte > 0),
	CONSTRAINT fk_pagoqr_cuenta FOREIGN KEY (chr_cuencodigo) REFERENCES dbo.Cuenta (chr_cuencodigo),
	CONSTRAINT fk_pagoqr_establecimiento FOREIGN KEY (chr_estacodigo) REFERENCES dbo.Establecimiento (chr_estacodigo),
	CONSTRAINT fk_pagoqr_codigoqr FOREIGN KEY (int_qrcodigo) REFERENCES dbo.CodigoQR (int_qrcodigo),
	CONSTRAINT fk_pagoqr_moneda FOREIGN KEY (chr_monecodigo) REFERENCES dbo.Moneda (chr_monecodigo),
	CONSTRAINT fk_pagoqr_empleado FOREIGN KEY (chr_emplcodigo) REFERENCES dbo.Empleado (chr_emplcodigo)
);
CREATE INDEX idx_pagoqr_cuenta ON dbo.PagoQR (chr_cuencodigo);
END;
GO

-- =====================================================================
-- Datos de prueba
-- =====================================================================

-- Agencias ilustrativas en Quito (no son sucursales reales).
INSERT INTO dbo.Agencia
(chr_agencodigo, vch_agennombre, vch_agendireccion, vch_agenciudad, vch_agentelefono,
 vch_agenhorario, vch_agenservicios, dec_agenlatitud, dec_agenlongitud, vch_agenestado)
SELECT v.* FROM (VALUES
('AGE001', N'Agencia EurekaBank Centro', N'Centro histórico de Quito', N'Quito', '022345678',
 N'Lunes a viernes 09:00-17:00', N'Cajeros, depósitos, retiros, créditos', -0.2201640, -78.5123270, 'ACTIVO'),
('AGE002', N'Agencia EurekaBank Norte', N'Sector norte de Quito', N'Quito', '022345679',
 N'Lunes a viernes 09:00-17:00', N'Cajeros, depósitos, retiros, atención al cliente', -0.1518200, -78.4841200, 'ACTIVO'),
('AGE003', N'Agencia EurekaBank Valle', N'Valle de Los Chillos', N'Quito', '022345680',
 N'Lunes a viernes 09:00-17:00', N'Cajeros, depósitos, retiros, créditos', -0.2920000, -78.4590000, 'ACTIVO'),
('AGE004', N'Agencia EurekaBank Cumbayá', N'Parroquia de Cumbayá', N'Quito', '022345681',
 N'Lunes a viernes 09:00-17:00, sábados 09:00-13:00', N'Cajeros, depósitos, retiros', -0.2010000, -78.4320000, 'ACTIVO'),
('AGE005', N'Agencia EurekaBank Sur', N'Sector Quitumbe, sur de Quito', N'Quito', '022345682',
 N'Lunes a viernes 09:00-17:00', N'Cajeros, depósitos, retiros, créditos, atención al cliente', -0.2905000, -78.5480000, 'ACTIVO'),
-- Casos de prueba: inactiva (no aparece) y con coordenadas fuera de rango (se descarta).
('AGE900', N'Agencia EurekaBank Cerrada', N'Agencia cerrada temporalmente', N'Quito', NULL,
 NULL, NULL, -0.1806530, -78.4678340, 'INACTIVO'),
('AGE901', N'Agencia con coordenadas erróneas', N'Registro de prueba', N'Quito', NULL,
 NULL, NULL, 123.4567890, -78.4678340, 'ACTIVO')
) AS v (chr_agencodigo, vch_agennombre, vch_agendireccion, vch_agenciudad, vch_agentelefono,
        vch_agenhorario, vch_agenservicios, dec_agenlatitud, dec_agenlongitud, vch_agenestado)
WHERE NOT EXISTS (SELECT 1 FROM dbo.Agencia a WHERE a.chr_agencodigo = v.chr_agencodigo);
GO

-- Titulares de las cuentas de los comercios.
INSERT INTO dbo.Cliente
(chr_cliecodigo, vch_cliepaterno, vch_cliematerno, vch_clienombre, chr_cliedni,
 vch_clieciudad, vch_cliedireccion, vch_clietelefono, vch_clieemail)
SELECT v.* FROM (VALUES
('00901', 'LOS ANDES', 'S.A.', 'SUPERMERCADO', '20999001', 'QUITO',
 'Av. Principal y Calle Central', '022345678', 'pagos@losandes.example'),
('00902', 'CENTRAL', 'CIA. LTDA.', 'FARMACIA', '20999002', 'QUITO',
 'Av. Amazonas y Naciones Unidas', '022345699', 'pagos@farmaciacentral.example')
) AS v (chr_cliecodigo, vch_cliepaterno, vch_cliematerno, vch_clienombre, chr_cliedni,
        vch_clieciudad, vch_cliedireccion, vch_clietelefono, vch_clieemail)
WHERE NOT EXISTS (SELECT 1 FROM dbo.Cliente c WHERE c.chr_cliecodigo = v.chr_cliecodigo);
GO

-- Cuentas receptoras: una en dólares (02) y otra en soles (01).
INSERT INTO dbo.Cuenta
(chr_cuencodigo, chr_monecodigo, chr_sucucodigo, chr_emplcreacuenta, chr_cliecodigo,
 dec_cuensaldo, dtt_cuenfechacreacion, vch_cuenestado, int_cuencontmov, chr_cuenclave)
SELECT v.chr_cuencodigo, v.chr_monecodigo, '001', '0001', v.chr_cliecodigo,
       500.00, CONVERT(date, GETDATE()), 'ACTIVO', 1, '123456'
FROM (VALUES ('00900001', '02', '00901'), ('00900002', '01', '00902'))
     AS v (chr_cuencodigo, chr_monecodigo, chr_cliecodigo)
WHERE NOT EXISTS (SELECT 1 FROM dbo.Cuenta c WHERE c.chr_cuencodigo = v.chr_cuencodigo);
GO

-- Movimiento de apertura, para que el saldo coincida con el historial.
INSERT INTO dbo.Movimiento
(chr_cuencodigo, int_movinumero, dtt_movifecha, chr_emplcodigo, chr_tipocodigo, dec_moviimporte, chr_cuenreferencia)
SELECT c.chr_cuencodigo, 1, CONVERT(date, GETDATE()), '0001', '001', 500.00, NULL
FROM dbo.Cuenta c
WHERE c.chr_cuencodigo IN ('00900001', '00900002')
  AND NOT EXISTS (SELECT 1 FROM dbo.Movimiento m WHERE m.chr_cuencodigo = c.chr_cuencodigo);
GO

INSERT INTO dbo.Establecimiento
(chr_estacodigo, vch_estanombre, chr_estaruc, vch_estadireccion, chr_cuencodigo, vch_estaestado)
SELECT v.* FROM (VALUES
('E0001', N'Supermercado Los Andes', '1799999999001', N'Av. Principal y Calle Central', '00900001', 'ACTIVO'),
('E0002', N'Farmacia Central', '1799999999002', N'Av. Amazonas y Naciones Unidas', '00900002', 'ACTIVO')
) AS v (chr_estacodigo, vch_estanombre, chr_estaruc, vch_estadireccion, chr_cuencodigo, vch_estaestado)
WHERE NOT EXISTS (SELECT 1 FROM dbo.Establecimiento e WHERE e.chr_estacodigo = v.chr_estacodigo);
GO

INSERT INTO dbo.CodigoQR (chr_estacodigo, vch_qrtoken, vch_qrestado, dtt_qrexpiracion)
SELECT v.chr_estacodigo, v.vch_qrtoken, v.vch_qrestado, v.dtt_qrexpiracion FROM (VALUES
('E0001', '3f1c9a2e-5b7d-4e8a-9c6f-1a2b3c4d5e6f', 'ACTIVO', CAST(NULL AS DATETIME2(0))),
('E0001', '00000000-0000-4000-8000-000000000001', 'INACTIVO', CAST(NULL AS DATETIME2(0))),
('E0001', '00000000-0000-4000-8000-000000000002', 'ACTIVO', CAST('2025-01-01T00:00:00' AS DATETIME2(0))),
('E0002', 'b7e4c2d1-8a9f-4e3b-9c5d-2f6a7b8c9d0e', 'ACTIVO', CAST(NULL AS DATETIME2(0)))
) AS v (chr_estacodigo, vch_qrtoken, vch_qrestado, dtt_qrexpiracion)
WHERE NOT EXISTS (SELECT 1 FROM dbo.CodigoQR q WHERE q.vch_qrtoken = v.vch_qrtoken);
GO
