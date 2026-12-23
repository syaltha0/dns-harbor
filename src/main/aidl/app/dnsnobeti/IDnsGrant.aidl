package app.dnsnobeti;

// No caller-supplied package, command, or permission.
interface IDnsGrant {
    boolean grantDns() = 1;
    void destroy() = 16777114;
}
