package ec.edu.monster.model;

/** Código QR de un establecimiento. El QR solo contiene EUREKABANK|PAY|token. */
public class CodigoQRData {

    private String token;
    private String estado;
    private boolean vigente;
    private String fechaExpiracion;
    private String establecimiento;
    private String ruc;
    private String direccion;
    private String cuentaReceptora;
    private String moneda;

    public CodigoQRData() {
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public String getEstado() {
        return estado;
    }

    public void setEstado(String estado) {
        this.estado = estado;
    }

    public boolean isVigente() {
        return vigente;
    }

    public void setVigente(boolean vigente) {
        this.vigente = vigente;
    }

    public String getFechaExpiracion() {
        return fechaExpiracion;
    }

    public void setFechaExpiracion(String fechaExpiracion) {
        this.fechaExpiracion = fechaExpiracion;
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

    public String getDireccion() {
        return direccion;
    }

    public void setDireccion(String direccion) {
        this.direccion = direccion;
    }

    public String getCuentaReceptora() {
        return cuentaReceptora;
    }

    public void setCuentaReceptora(String cuentaReceptora) {
        this.cuentaReceptora = cuentaReceptora;
    }

    public String getMoneda() {
        return moneda;
    }

    public void setMoneda(String moneda) {
        this.moneda = moneda;
    }
}
