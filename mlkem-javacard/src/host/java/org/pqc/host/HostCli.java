package org.pqc.host;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;

import org.pqc.oracle.MlKemOracle;

/**
 * Command-line host for the ML-KEM-768 Encaps applet, over a PC/SC reader.
 *
 * <pre>
 * mlkem-host keygen PREFIX                       peer key pair: PREFIX.ek.hex, PREFIX.dk.hex
 * mlkem-host [--reader R] info                   version, life-cycle state, attack events
 * mlkem-host [--reader R] perso --ek FILE [--lock]   register the peer key
 * mlkem-host [--reader R] encaps                 one Encaps; prints c in hex
 * mlkem-host [--reader R] check --dk FILE [--runs N] Encaps on the card, Decaps on the host
 *
 * PQ-SUCI (SUPI options: --mcc 001 --mnc 01 --msin 0123456789 [--ri 0] [--key-id 1]):
 * mlkem-host [--reader R] perso --ek FILE SUPI-OPTIONS [--lock]  peer key and SUPI together
 * mlkem-host [--reader R] suci-perso SUPI-OPTIONS          SET_SUPI only (V2: before LOCK)
 * mlkem-host [--reader R] get-identity                     GET IDENTITY: prints the SUCI in hex
 * mlkem-host [--reader R] suci-check --dk FILE [--imsi D] [--runs N]  GET IDENTITY + SIDF
 * mlkem-host deconceal --dk FILE --suci HEX|FILE           SIDF only, no card
 * </pre>
 * V2 needs the issuer key for perso and suci-perso: MLKEM_ISSUER_KEY (64 hex digits) or
 * --issuer-key-file FILE.
 */
public final class HostCli {

    private HostCli() {
    }

    public static void main(String[] argv) {
        try {
            System.exit(run(argv));
        } catch (MlkemCard.CardError e) {
            System.err.println("Card error: " + e.getMessage());
            System.exit(2);
        } catch (Exception e) {
            System.err.println("Error: " + e.getMessage());
            System.exit(1);
        }
    }

    static int run(String[] argv) throws Exception {
        List<String> args = new ArrayList<>(List.of(argv));
        String reader = option(args, "--reader");
        if (args.isEmpty()) {
            usage();
            return 1;
        }
        String cmd = args.remove(0);
        if (cmd.equals("keygen")) {
            if (args.size() != 1) {
                usage();
                return 1;
            }
            String[] kp = MlKemOracle.keyPair();
            Path ek = Path.of(args.get(0) + ".ek.hex");
            Path dk = Path.of(args.get(0) + ".dk.hex");
            Files.writeString(ek, kp[0] + "\n");
            Files.writeString(dk, kp[1] + "\n");
            try {
                Files.setPosixFilePermissions(dk, PosixFilePermissions.fromString("rw-------"));
            } catch (UnsupportedOperationException ignored) {
                // not a POSIX file system
            }
            System.out.println("Wrote " + ek + " (public) and " + dk + " (private: keep it on the peer)");
            return 0;
        }
        if (cmd.equals("deconceal")) {
            byte[] dk = readHex(require(option(args, "--dk"), "--dk FILE"));
            String s = require(option(args, "--suci"), "--suci HEX|FILE");
            byte[] suci = Files.exists(Path.of(s)) ? readHex(s) : MlkemCard.hex(s);
            System.out.println(Suci.deconceal(suci, decaps(dk)));
            return 0;
        }
        try (Transport io = new PcscTransport(reader)) {
            MlkemCard card = new MlkemCard(io);
            card.select();
            switch (cmd) {
                case "info":
                    System.out.println(card.info());
                    return 0;
                case "perso": {
                    byte[] ek = readHex(require(option(args, "--ek"), "--ek FILE"));
                    boolean lock = args.remove("--lock");
                    byte[] supi = args.contains("--msin") ? supi(args) : null;
                    MlkemCard.Info info = card.info();
                    byte[] issuerKey = null;
                    if (info.version == 2) {
                        issuerKey = issuerKey(option(args, "--issuer-key-file"));
                    }
                    card.personalise(ek, issuerKey, supi, lock);
                    System.out.println("Registered the peer key" + (supi != null ? " and the SUPI" : "")
                            + (lock ? ", locked" : "") + ": " + card.info());
                    return 0;
                }
                case "suci-perso": {
                    byte[] supi = supi(args);
                    byte[] issuerKey = card.info().version == 2 ? issuerKey(option(args, "--issuer-key-file")) : null;
                    card.setSupi(supi, issuerKey);
                    System.out.println("Stored the SUPI record " + MlkemCard.hex(supi));
                    return 0;
                }
                case "get-identity":
                    System.out.println(MlkemCard.hex(card.getIdentity()));
                    return 0;
                case "suci-check": {
                    byte[] dk = readHex(require(option(args, "--dk"), "--dk FILE"));
                    String runs = option(args, "--runs");
                    System.out.println(SuciCheck.run(card, option(args, "--imsi"),
                            runs == null ? 5 : Integer.parseInt(runs), decaps(dk)));
                    return 0;
                }
                case "encaps":
                    System.out.println(MlkemCard.hex(card.encaps()));
                    return 0;
                case "check": {
                    byte[] dk = readHex(require(option(args, "--dk"), "--dk FILE"));
                    String runs = option(args, "--runs");
                    System.out.println(Check.run(card, dk, runs == null ? 5 : Integer.parseInt(runs),
                            (d, c) -> MlkemCard.hex(MlKemOracle.decaps(MlkemCard.hex(d), MlkemCard.hex(c)))));
                    System.out.println(card.info());
                    return 0;
                }
                default:
                    usage();
                    return 1;
            }
        }
    }

    /** The home network's Decaps: c -> K, with BouncyCastle. */
    private static java.util.function.Function<byte[], byte[]> decaps(byte[] dk) {
        return c -> MlkemCard.hex(MlKemOracle.decaps(MlkemCard.hex(dk), MlkemCard.hex(c)));
    }

    private static byte[] supi(List<String> args) {
        String ri = option(args, "--ri");
        String keyId = option(args, "--key-id");
        return Suci.encodeSupi(require(option(args, "--mcc"), "--mcc"), require(option(args, "--mnc"), "--mnc"),
                require(option(args, "--msin"), "--msin"), ri == null ? "0" : ri,
                keyId == null ? 1 : Integer.parseInt(keyId));
    }

    private static byte[] issuerKey(String file) throws Exception {
        String hex = file != null ? Files.readString(Path.of(file)) : System.getenv("MLKEM_ISSUER_KEY");
        if (hex == null) {
            throw new IllegalArgumentException(
                    "V2 needs the issuer key: set MLKEM_ISSUER_KEY or pass --issuer-key-file FILE");
        }
        byte[] k = MlkemCard.hex(hex.trim());
        if (k.length != 32) {
            throw new IllegalArgumentException("the issuer key must be 32 bytes (64 hex digits)");
        }
        return k;
    }

    private static byte[] readHex(String file) throws Exception {
        return MlkemCard.hex(new String(Files.readAllBytes(Path.of(file)), StandardCharsets.US_ASCII).trim());
    }

    private static String option(List<String> args, String name) {
        int i = args.indexOf(name);
        if (i < 0 || i + 1 >= args.size()) {
            return null;
        }
        String v = args.remove(i + 1);
        args.remove(i);
        return v;
    }

    private static String require(String v, String what) {
        if (v == null) {
            throw new IllegalArgumentException("missing " + what);
        }
        return v;
    }

    private static void usage() {
        System.err.println(String.join("\n",
                "usage: mlkem-host keygen PREFIX",
                "       mlkem-host [--reader NAME] info",
                "       mlkem-host [--reader NAME] perso --ek FILE [--lock] [--issuer-key-file FILE]",
                "       mlkem-host [--reader NAME] encaps",
                "       mlkem-host [--reader NAME] check --dk FILE [--runs N]",
                "       mlkem-host [--reader NAME] perso --ek FILE SUPI [--lock]",
                "       mlkem-host [--reader NAME] suci-perso SUPI",
                "       mlkem-host [--reader NAME] get-identity",
                "       mlkem-host [--reader NAME] suci-check --dk FILE [--imsi DIGITS] [--runs N]",
                "       mlkem-host deconceal --dk FILE --suci HEX|FILE",
                "SUPI = --mcc 001 --mnc 01 --msin 0123456789 [--ri 0] [--key-id 1]",
                "V2 perso and suci-perso read the issuer key from MLKEM_ISSUER_KEY or --issuer-key-file."));
    }
}
