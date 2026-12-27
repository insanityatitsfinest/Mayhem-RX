import com.android.apksig.ApkSigner;
import com.android.apksig.ApkVerifier;
import java.io.File;
import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;

/** Local release step. Use only trusted QA inputs verified against the build checksum. */
public final class SignRx {
    public static void main(String[] args) throws Exception {
        if (args.length != 4) throw new IllegalArgumentException("input.apk output.apk keystore.p12 password-file");
        File out = new File(args[1]);
        if (out.exists()) throw new IllegalArgumentException("Refusing to overwrite file");
        KeyStore ks = KeyStore.getInstance("PKCS12");
        char[] pass = Files.readString(Path.of(args[3])).strip().toCharArray();
        try (var in = Files.newInputStream(Path.of(args[2]))) { ks.load(in,pass); }
        var cert = (X509Certificate) ks.getCertificate("mayhemrx");
        String fingerprint = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(cert.getEncoded()));
        if (!fingerprint.equals("5399a81c3fa737d491ad920e3816233360bfce0ad4dc0b77cbce728fc99fbeaf"))
            throw new SecurityException("Certificate would break in-place updates");
        var key = (PrivateKey) ks.getKey("mayhemrx",pass);
        Arrays.fill(pass,'\0');
        var signer = new ApkSigner.SignerConfig.Builder("RX",key,List.of(cert)).build();
        new ApkSigner.Builder(List.of(signer)).setInputApk(new File(args[0])).setOutputApk(out)
            .setOtherSignersSignaturesPreserved(false).setV1SigningEnabled(false)
            .setV2SigningEnabled(true).setV3SigningEnabled(true).build().sign();
        var result = new ApkVerifier.Builder(out).build().verify();
        if (!result.isVerified() || !result.isVerifiedUsingV2Scheme() || !result.isVerifiedUsingV3Scheme()
            || !result.getSignerCertificates().equals(List.of(cert))) {
            Files.delete(out.toPath());
            throw new SecurityException("APK verification failed " + result.getErrors());
        }
        System.out.println("Verified v2/v3, certificate SHA-256 " +
            HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(cert.getEncoded())));
    }
}
