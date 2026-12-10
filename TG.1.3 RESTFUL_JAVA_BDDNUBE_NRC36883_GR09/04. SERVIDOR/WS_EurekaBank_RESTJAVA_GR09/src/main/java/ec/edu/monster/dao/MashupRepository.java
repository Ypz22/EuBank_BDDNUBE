package ec.edu.monster.dao;

import ec.edu.monster.db.AccesoDB;
import ec.edu.monster.model.AgenciaData;
import ec.edu.monster.model.CodigoQRData;
import ec.edu.monster.model.PagoQRData;
import ec.edu.monster.model.ResultadoPagoQR;
import ec.edu.monster.model.ValidacionQR;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Acceso a datos del mashup: agencias, códigos QR y pagos QR (MySQL). */
public class MashupRepository {

    private static final String TIPO_TRANSF_INGRESO = "008";
    private static final String TIPO_TRANSF_SALIDA = "009";
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final EurekaRepository cuentas = new EurekaRepository();

    /** Agencias activas con coordenadas válidas. */
    public List<AgenciaData> leerAgencias() {
        String sql = "SELECT chr_agencodigo, vch_agennombre, vch_agendireccion, vch_agenciudad, vch_agentelefono, "
                + "vch_agenhorario, vch_agenservicios, dec_agenlatitud, dec_agenlongitud "
                + "FROM Agencia WHERE vch_agenestado = 'ACTIVO' "
                + "AND dec_agenlatitud BETWEEN -90 AND 90 AND dec_agenlongitud BETWEEN -180 AND 180 "
                + "ORDER BY chr_agencodigo";
        List<AgenciaData> lista = new ArrayList<>();
        try (Connection cn = AccesoDB.getConnection();
                PreparedStatement ps = cn.prepareStatement(sql);
                ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                AgenciaData a = new AgenciaData();
                a.setCodigo(rs.getString(1).trim());
                a.setNombre(rs.getString(2));
                a.setDireccion(rs.getString(3));
                a.setCiudad(rs.getString(4));
                a.setTelefono(rs.getString(5));
                a.setHorario(rs.getString(6));
                a.setServicios(rs.getString(7));
                a.setLatitud(rs.getDouble(8));
                a.setLongitud(rs.getDouble(9));
                lista.add(a);
            }
        } catch (SQLException e) {
            throw new RuntimeException("Error al leer agencias: " + e.getMessage(), e);
        }
        return lista;
    }

    /** Todos los códigos QR, indicando cuáles están vigentes para pagar. */
    public List<CodigoQRData> leerCodigosQR() {
        String sql = SELECT_QR + "ORDER BY e.vch_estanombre, q.int_qrcodigo";
        List<CodigoQRData> lista = new ArrayList<>();
        try (Connection cn = AccesoDB.getConnection();
                PreparedStatement ps = cn.prepareStatement(sql);
                ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                QrInfo qr = QrInfo.leer(rs);
                CodigoQRData d = new CodigoQRData();
                d.setToken(qr.token);
                d.setEstado(qr.estado);
                d.setVigente(qr.motivoNoVigente() == null);
                d.setFechaExpiracion(qr.expiracion == null ? null : qr.expiracion.toLocalDateTime().format(FECHA));
                d.setEstablecimiento(qr.establecimiento);
                d.setRuc(qr.ruc);
                d.setDireccion(qr.direccion);
                d.setCuentaReceptora(qr.cuentaReceptora);
                d.setMoneda(qr.moneda);
                lista.add(d);
            }
        } catch (SQLException e) {
            throw new RuntimeException("Error al leer códigos QR: " + e.getMessage(), e);
        }
        return lista;
    }

    /** Busca el QR y comprueba que se pueda usar para pagar. */
    public ValidacionQR validarQR(String token) {
        ValidacionQR v = new ValidacionQR();
        v.setToken(token);
        try (Connection cn = AccesoDB.getConnection()) {
            QrInfo qr = buscarQR(cn, token, false);
            String motivo = qr == null ? "Código QR no encontrado" : qr.motivoNoVigente();
            if (motivo != null) {
                v.setCodigo(-1);
                v.setMensaje(motivo);
                return v;
            }
            v.setCodigo(1);
            v.setMensaje("Código QR válido");
            v.setEstablecimiento(qr.establecimiento);
            v.setRuc(qr.ruc);
            v.setDireccion(qr.direccion);
            v.setCuentaReceptora(qr.cuentaReceptora);
            v.setMoneda(qr.moneda);
            return v;
        } catch (SQLException e) {
            throw new RuntimeException("Error al validar el código QR: " + e.getMessage(), e);
        }
    }

    /**
     * Paga a un establecimiento: debita la cuenta de origen, acredita la cuenta del comercio y
     * registra el pago, todo en una sola transacción. La clave de idempotencia evita cobrar dos veces.
     */
    public ResultadoPagoQR pagarQR(String cuentaOrigen, String token, BigDecimal importe,
            String claveIdempotencia, String codEmp) {
        Connection cn = null;
        try {
            cn = AccesoDB.getConnection();
            cn.setAutoCommit(false);
            cuentas.validarEmpleado(cn, codEmp);

            if (existeClave(cn, claveIdempotencia)) {
                throw new IllegalStateException("La solicitud ya fue procesada");
            }
            QrInfo qr = buscarQR(cn, token, true);
            String motivo = qr == null ? "Código QR no encontrado" : qr.motivoNoVigente();
            if (motivo != null) {
                throw new IllegalArgumentException(motivo);
            }
            if (cuentaOrigen.equals(qr.cuentaReceptora)) {
                throw new IllegalArgumentException("La cuenta de origen no puede ser la del comercio");
            }

            // Bloquea ambas cuentas en orden para evitar bloqueos cruzados entre pagos simultáneos.
            String primera = cuentaOrigen.compareTo(qr.cuentaReceptora) < 0 ? cuentaOrigen : qr.cuentaReceptora;
            String segunda = primera.equals(cuentaOrigen) ? qr.cuentaReceptora : cuentaOrigen;
            String[] datosPrimera = bloquearCuenta(cn, primera);
            String[] datosSegunda = bloquearCuenta(cn, segunda);
            String[] origen = primera.equals(cuentaOrigen) ? datosPrimera : datosSegunda;
            if (origen == null) {
                throw new IllegalArgumentException("La cuenta " + cuentaOrigen + " no existe");
            }
            if (!"ACTIVO".equals(origen[1])) {
                throw new IllegalArgumentException("La cuenta " + cuentaOrigen + " no está activa");
            }
            if (!origen[0].equals(qr.moneda)) {
                throw new IllegalArgumentException("La moneda de la cuenta no coincide con la del comercio");
            }
            if (new BigDecimal(origen[2]).compareTo(importe) < 0) {
                throw new IllegalArgumentException("Saldo insuficiente en la cuenta " + cuentaOrigen);
            }

            cuentas.procesarCuenta(cn, cuentaOrigen, importe.doubleValue(), codEmp, TIPO_TRANSF_SALIDA, false, qr.cuentaReceptora);
            cuentas.procesarCuenta(cn, qr.cuentaReceptora, importe.doubleValue(), codEmp, TIPO_TRANSF_INGRESO, true, cuentaOrigen);

            String referencia = "EB-" + UUID.randomUUID().toString().toUpperCase(Locale.ROOT);
            LocalDateTime ahora = LocalDateTime.now().withNano(0);
            String sql = "INSERT INTO PagoQR (vch_pagoreferencia, chr_cuencodigo, chr_estacodigo, int_qrcodigo, "
                    + "dec_pagoimporte, chr_monecodigo, vch_pagoestado, vch_pagoclave, dtt_pagofecha, chr_emplcodigo) "
                    + "VALUES (?, ?, ?, ?, ?, ?, 'CONFIRMADO', ?, ?, ?)";
            try (PreparedStatement ps = cn.prepareStatement(sql)) {
                ps.setString(1, referencia);
                ps.setString(2, cuentaOrigen);
                ps.setString(3, qr.codigoEstablecimiento);
                ps.setInt(4, qr.id);
                ps.setBigDecimal(5, importe);
                ps.setString(6, qr.moneda);
                ps.setString(7, claveIdempotencia);
                ps.setTimestamp(8, Timestamp.valueOf(ahora));
                ps.setString(9, codEmp);
                ps.executeUpdate();
            }
            cn.commit();

            ResultadoPagoQR r = new ResultadoPagoQR();
            r.setCodigo(1);
            r.setMensaje("Pago realizado correctamente");
            r.setReferencia(referencia);
            r.setFecha(ahora.format(FECHA));
            r.setCuentaOrigen(cuentaOrigen);
            r.setEstablecimiento(qr.establecimiento);
            r.setRuc(qr.ruc);
            r.setImporte(importe);
            r.setMoneda(qr.moneda);
            return r;
        } catch (SQLIntegrityConstraintViolationException e) {
            rollback(cn);
            return error("La solicitud ya fue procesada");
        } catch (SQLException e) {
            rollback(cn);
            return error(e.getMessage());
        } catch (RuntimeException e) {
            rollback(cn);
            return error(e.getMessage());
        } finally {
            close(cn);
        }
    }

    /** Pagos QR; si se indica una cuenta, solo los que hizo o recibió esa cuenta. */
    public List<PagoQRData> leerPagosQR(String cuenta) {
        boolean filtrar = cuenta != null && !cuenta.isBlank();
        String sql = "SELECT p.vch_pagoreferencia, p.dtt_pagofecha, p.chr_cuencodigo, "
                + "cl.vch_cliepaterno, cl.vch_cliematerno, cl.vch_clienombre, "
                + "e.vch_estanombre, e.chr_estaruc, e.chr_cuencodigo, p.dec_pagoimporte, p.chr_monecodigo, p.vch_pagoestado "
                + "FROM PagoQR p "
                + "INNER JOIN Establecimiento e ON e.chr_estacodigo = p.chr_estacodigo "
                + "INNER JOIN Cuenta c ON c.chr_cuencodigo = p.chr_cuencodigo "
                + "INNER JOIN Cliente cl ON cl.chr_cliecodigo = c.chr_cliecodigo "
                + (filtrar ? "WHERE p.chr_cuencodigo = ? OR e.chr_cuencodigo = ? " : "")
                + "ORDER BY p.dtt_pagofecha DESC, p.int_pagocodigo DESC";
        List<PagoQRData> lista = new ArrayList<>();
        try (Connection cn = AccesoDB.getConnection(); PreparedStatement ps = cn.prepareStatement(sql)) {
            if (filtrar) {
                ps.setString(1, cuenta.trim());
                ps.setString(2, cuenta.trim());
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    PagoQRData p = new PagoQRData();
                    p.setReferencia(rs.getString(1));
                    p.setFecha(rs.getTimestamp(2).toLocalDateTime().format(FECHA));
                    p.setCuentaOrigen(rs.getString(3).trim());
                    p.setNombreCliente((rs.getString(4) + " " + rs.getString(5) + ", " + rs.getString(6)).trim());
                    p.setEstablecimiento(rs.getString(7));
                    p.setRuc(rs.getString(8).trim());
                    p.setCuentaReceptora(rs.getString(9).trim());
                    p.setImporte(rs.getBigDecimal(10));
                    p.setMoneda(rs.getString(11).trim());
                    p.setEstado(rs.getString(12));
                    lista.add(p);
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Error al leer pagos QR: " + e.getMessage(), e);
        }
        return lista;
    }

    // ------------------------------------------------------------------ apoyo

    private static final String SELECT_QR = "SELECT q.int_qrcodigo, q.vch_qrtoken, q.vch_qrestado, q.dtt_qrexpiracion, "
            + "CASE WHEN q.dtt_qrexpiracion IS NOT NULL AND q.dtt_qrexpiracion <= NOW() THEN 1 ELSE 0 END AS expirado, "
            + "e.chr_estacodigo, e.vch_estanombre, e.chr_estaruc, e.vch_estadireccion, e.vch_estaestado, "
            + "e.chr_cuencodigo, c.chr_monecodigo "
            + "FROM CodigoQR q "
            + "INNER JOIN Establecimiento e ON e.chr_estacodigo = q.chr_estacodigo "
            + "INNER JOIN Cuenta c ON c.chr_cuencodigo = e.chr_cuencodigo ";

    private QrInfo buscarQR(Connection cn, String token, boolean bloquear) throws SQLException {
        String sql = SELECT_QR + "WHERE q.vch_qrtoken = ?" + (bloquear ? " FOR UPDATE" : "");
        try (PreparedStatement ps = cn.prepareStatement(sql)) {
            ps.setString(1, token);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? QrInfo.leer(rs) : null;
            }
        }
    }

    /** Devuelve {moneda, estado, saldo} de la cuenta bloqueada, o null si no existe. */
    private String[] bloquearCuenta(Connection cn, String cuenta) throws SQLException {
        String sql = "SELECT chr_monecodigo, vch_cuenestado, dec_cuensaldo FROM Cuenta WHERE chr_cuencodigo = ? FOR UPDATE";
        try (PreparedStatement ps = cn.prepareStatement(sql)) {
            ps.setString(1, cuenta);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next()
                        ? new String[]{rs.getString(1).trim(), rs.getString(2), rs.getBigDecimal(3).toPlainString()}
                        : null;
            }
        }
    }

    private boolean existeClave(Connection cn, String clave) throws SQLException {
        try (PreparedStatement ps = cn.prepareStatement("SELECT 1 FROM PagoQR WHERE vch_pagoclave = ?")) {
            ps.setString(1, clave);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static ResultadoPagoQR error(String mensaje) {
        ResultadoPagoQR r = new ResultadoPagoQR();
        r.setCodigo(-1);
        r.setMensaje(mensaje == null || mensaje.isBlank() ? "No se pudo procesar el pago" : mensaje);
        return r;
    }

    private static void rollback(Connection cn) {
        if (cn != null) {
            try {
                cn.rollback();
            } catch (SQLException ignored) {
            }
        }
    }

    private static void close(Connection cn) {
        if (cn != null) {
            try {
                cn.close();
            } catch (SQLException ignored) {
            }
        }
    }

    /** Fila de CodigoQR con su establecimiento. */
    private static final class QrInfo {
        int id;
        String token;
        String estado;
        Timestamp expiracion;
        boolean expirado;
        String codigoEstablecimiento;
        String establecimiento;
        String ruc;
        String direccion;
        String estadoEstablecimiento;
        String cuentaReceptora;
        String moneda;

        static QrInfo leer(ResultSet rs) throws SQLException {
            QrInfo q = new QrInfo();
            q.id = rs.getInt(1);
            q.token = rs.getString(2);
            q.estado = rs.getString(3);
            q.expiracion = rs.getTimestamp(4);
            q.expirado = rs.getInt(5) == 1;
            q.codigoEstablecimiento = rs.getString(6).trim();
            q.establecimiento = rs.getString(7);
            q.ruc = rs.getString(8).trim();
            q.direccion = rs.getString(9);
            q.estadoEstablecimiento = rs.getString(10);
            q.cuentaReceptora = rs.getString(11).trim();
            q.moneda = rs.getString(12).trim();
            return q;
        }

        /** null si el QR se puede usar; si no, el motivo para el usuario. */
        String motivoNoVigente() {
            if (!"ACTIVO".equals(estado)) {
                return "Código QR inactivo";
            }
            if (expirado) {
                return "Código QR expirado";
            }
            if (!"ACTIVO".equals(estadoEstablecimiento)) {
                return "Establecimiento inactivo";
            }
            return null;
        }
    }
}
