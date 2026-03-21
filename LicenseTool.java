import javax.crypto.*;
import javax.crypto.spec.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Base64;

public class LicenseTool {

    public static void main(String[] args) throws Exception {

        if (args.length == 0) {
            System.out.println(
                "Usage:\n" +
                "  gen-keys\n" +
                "  prlic \"YYYY-MM-DD HH:mm\" maxOrders MiPass1234\n" +
                "  prlic-days days maxOrders MiPass1234\n\n" +
                "Examples:\n" +
                "  prlic \"2026-03-01 12:00\" 500 MiPass1234\n" +
                "  prlic-days 14 200 MiPass1234\n"
            );
            return;
        }

        switch (args[0]) {
            case "gen-keys":
                generateKeys();
                return;
            case "prlic":
                generatePrlicFixedDate(args);
                return;
            case "prlic-days":
                generatePrlicDays(args);
                return;
            default:
                throw new RuntimeException("Unknown command: " + args[0]);
        }
    }

    private static void generateKeys() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
        kpg.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair keyPair = kpg.generateKeyPair();

        String pub = Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded());
        String priv = Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded());

        System.out.println("PUBLIC KEY (put in app):\n" + pub);
        System.out.println("\nPRIVATE KEY (keep on PC only):\n" + priv);
    }

    // prlic "YYYY-MM-DD HH:mm" maxOrders password
    private static void generatePrlicFixedDate(String[] args) throws Exception {
        if (args.length < 4) throw new RuntimeException("Bad args");

        String dateStr = args[1];
        int maxOrders = Integer.parseInt(args[2]);
        String password = args[3];

        // Interpretar la fecha como HORA LOCAL del PC y convertir a UTC
        DateTimeFormatter f = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
        LocalDateTime localExp = LocalDateTime.parse(dateStr, f);
        ZoneId localZone = ZoneId.systemDefault();
        long expUtc = localExp.atZone(localZone).toInstant().toEpochMilli();

        generateAndPrintPrlic(expUtc, maxOrders, password);
    }

    // prlic-days days maxOrders password
    private static void generatePrlicDays(String[] args) throws Exception {
        if (args.length < 4) throw new RuntimeException("Bad args");

        int days = Integer.parseInt(args[1]);
        int maxOrders = Integer.parseInt(args[2]);
        String password = args[3];

        if (days <= 0) throw new RuntimeException("days must be > 0");
        long nowUtc = System.currentTimeMillis();
        long expUtc = nowUtc + Duration.ofDays(days).toMillis();

        generateAndPrintPrlic(expUtc, maxOrders, password);
    }

    private static void generateAndPrintPrlic(long expUtcMs, int maxOrders, String password) throws Exception {

        long iatUtc = System.currentTimeMillis();

        String payloadJson =
            "{"
          + "\"ver\":1,"
          + "\"pkg\":\"com.tecopeco.pedidoruta\","
          + "\"iatUtcMs\":" + iatUtc + ","
          + "\"expUtcMs\":" + expUtcMs + ","
          + "\"maxOrders\":" + maxOrders
          + "}";

        // ✅ RECOMENDADO: clave privada desde variable de entorno (para no dejarla hardcode)
        // set PEDIDORUTA_PRIV_B64=....
        String envPriv = System.getenv("PEDIDORUTA_PRIV_B64");

        // Si no existe env var, usa la que pegaste (solo para pruebas)
        String privB64 = (envPriv != null && !envPriv.trim().isEmpty())
                ? envPriv.trim()
                : "MEECAQAwEwYHKoZIzj0CAQYIKoZIzj0DAQcEJzAlAgEBBCCUJJRHEnEZB2YW9wm+wUOsgtijrIPOHszfFjbE55s9hg==";

        byte[] privateKeyBytes = Base64.getDecoder().decode(privB64);

        PrivateKey priv = KeyFactory.getInstance("EC")
                .generatePrivate(new PKCS8EncodedKeySpec(privateKeyBytes));

        Signature sig = Signature.getInstance("SHA256withECDSA");
        sig.initSign(priv);
        sig.update(payloadJson.getBytes(StandardCharsets.UTF_8));
        byte[] signature = sig.sign();

        String token = b64u(payloadJson.getBytes(StandardCharsets.UTF_8)) + "." + b64u(signature);

        byte[] salt = rnd(16);
        byte[] nonce = rnd(12);
        int it = 150000;

        SecretKey aes = derive(password, salt, it);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, aes, new GCMParameterSpec(128, nonce));

        // Inner cifrado: además puedes meter usedOrders/lastTrusted... si quieres, pero no es obligatorio
        String innerJson = "{\"licenseToken\":\"" + token + "\"}";
        byte[] ct = c.doFinal(innerJson.getBytes(StandardCharsets.UTF_8));

        String prlic =
            "{\n" +
            "  \"v\":1,\n" +
            "  \"kdf\":\"PBKDF2-HMAC-SHA256\",\n" +
            "  \"it\":" + it + ",\n" +
            "  \"salt\":\"" + b64(salt) + "\",\n" +
            "  \"nonce\":\"" + b64(nonce) + "\",\n" +
            "  \"ct\":\"" + b64(ct) + "\"\n" +
            "}\n";

        System.out.println("\n=== .prlic ===\n");
        System.out.println(prlic);

        System.out.println("=== INFO (para comprobar) ===");
        System.out.println("iatUtcMs=" + iatUtc);
        System.out.println("expUtcMs=" + expUtcMs);
        System.out.println("maxOrders=" + maxOrders);
        System.out.println("localZone=" + ZoneId.systemDefault());
    }

    private static byte[] rnd(int n) {
        byte[] b = new byte[n];
        new SecureRandom().nextBytes(b);
        return b;
    }

    private static SecretKey derive(String p, byte[] s, int it) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(p.toCharArray(), s, it, 256);
        SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        return new SecretKeySpec(f.generateSecret(spec).getEncoded(), "AES");
    }

    private static String b64(byte[] b) {
        return Base64.getEncoder().encodeToString(b);
    }

    private static String b64u(byte[] b) {
        return b64(b).replace("+","-").replace("/","_").replace("=","");
    }
}