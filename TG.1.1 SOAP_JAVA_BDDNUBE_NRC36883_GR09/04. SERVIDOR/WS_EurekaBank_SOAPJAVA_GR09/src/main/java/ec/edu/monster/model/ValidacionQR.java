package ec.edu.monster.model;

/** Resultado de validar un QR antes de pagar. codigo 1 = válido, -1 = error. */
public class ValidacionQR {

    private int codigo;
    private String mensaje;
    private String token;
    private String establecimiento;
    private String ruc;
    private String direccion;
    private String cuentaReceptora;
    private String moneda;

    public ValidacionQR() {
    }

    public int getCodigo() {
        return codigo;
    }

    public void setCodigo(int codigo) {
        this.codigo = codigo;
    }

    public String getMensaje() {
        return mensaje;
    }

    public void setMensaje(String mensaje) {
        this.mensaje = mensaje;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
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
