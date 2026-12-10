package ec.edu.monster.model;

/** Pago QR registrado, para el historial de pagos. */
public class PagoQRData {

    private String referencia;
    private String fecha;
    private String cuentaOrigen;
    private String nombreCliente;
    private String establecimiento;
    private String ruc;
    private String cuentaReceptora;
    private java.math.BigDecimal importe;
    private String moneda;
    private String estado;

    public PagoQRData() {
    }

    public String getReferencia() {
        return referencia;
    }

    public void setReferencia(String referencia) {
        this.referencia = referencia;
    }

    public String getFecha() {
        return fecha;
    }

    public void setFecha(String fecha) {
        this.fecha = fecha;
    }

    public String getCuentaOrigen() {
        return cuentaOrigen;
    }

    public void setCuentaOrigen(String cuentaOrigen) {
        this.cuentaOrigen = cuentaOrigen;
    }

    public String getNombreCliente() {
        return nombreCliente;
    }

    public void setNombreCliente(String nombreCliente) {
        this.nombreCliente = nombreCliente;
    }

    public String getEstablecimiento() {
        return establecimiento;
    }

    public void setEstablecimiento(String establecimiento) {
        this.establecimiento = establecimiento;
    }

    public String getRuc() {
        return ruc;
    }

    public void setRuc(String ruc) {
        this.ruc = ruc;
    }

    public String getCuentaReceptora() {
        return cuentaReceptora;
    }

    public void setCuentaReceptora(String cuentaReceptora) {
        this.cuentaReceptora = cuentaReceptora;
    }

    public java.math.BigDecimal getImporte() {
        return importe;
    }

    public void setImporte(java.math.BigDecimal importe) {
        this.importe = importe;
    }

    public String getMoneda() {
        return moneda;
    }

    public void setMoneda(String moneda) {
        this.moneda = moneda;
    }

    public String getEstado() {
        return estado;
    }

    public void setEstado(String estado) {
        this.estado = estado;
    }
}
