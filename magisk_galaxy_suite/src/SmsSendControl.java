import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

public final class SmsSendControl {
    private static byte[] hexToBytes(String hex) {
        int len = hex.length();
        if ((len & 1) != 0) throw new IllegalArgumentException("Odd hex length");
        byte[] out = new byte[len / 2];
        for (int i = 0; i < len; i += 2) {
            int hi = Character.digit(hex.charAt(i), 16);
            int lo = Character.digit(hex.charAt(i + 1), 16);
            if (hi < 0 || lo < 0) throw new IllegalArgumentException("Invalid hex char");
            out[i / 2] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    private static Object getISms() throws Exception {
        Class<?> smCls = Class.forName("android.os.ServiceManager");
        Method getSvc = smCls.getMethod("getService", String.class);
        IBinder binder = (IBinder) getSvc.invoke(null, "isms");
        if (binder == null) throw new IllegalStateException("isms binder is null");
        Class<?> stubCls = Class.forName("com.android.internal.telephony.ISms$Stub");
        Method asIf = stubCls.getMethod("asInterface", IBinder.class);
        return asIf.invoke(null, binder);
    }

    private static int getDefaultSmsSubId() {
        try {
            Class<?> smCls = Class.forName("android.os.ServiceManager");
            IBinder binder = (IBinder) smCls.getMethod("getService", String.class).invoke(null, "isub");
            if (binder != null) {
                Class<?> stubCls = Class.forName("com.android.internal.telephony.ISub$Stub");
                Object isub = stubCls.getMethod("asInterface", IBinder.class).invoke(null, binder);
                if (isub != null) {
                    Object res = isub.getClass().getMethod("getDefaultSmsSubId").invoke(isub);
                    if (res instanceof Integer) return ((Integer) res).intValue();
                }
            }
        } catch (Throwable ignored) {}
        return 1;
    }

    private static Method findSendTextMethod(Object isms) {
        Method fallback = null;
        for (Method m : isms.getClass().getMethods()) {
            if ("sendTextForSubscriber".equals(m.getName())) {
                Class<?>[] pt = m.getParameterTypes();
                // Android 12/13 signature:
                // (int subId, String callingPkg, String callingAttrTag, String destAddr, String scAddr, String text, PendingIntent sentIntent, PendingIntent deliveryIntent, boolean persistMessageForNonDefaultSmsApp, long messageId)
                if (pt.length >= 8 && pt[0] == int.class && pt[1] == String.class) {
                    if (pt.length == 10) return m;
                    fallback = m;
                }
            }
        }
        return fallback;
    }

    public static void main(String[] args) {
        if (args.length < 1) {
            System.err.println("Usage: SmsSendControl check [subId] | send <subId> <dest> <utf8_hex>");
            System.exit(2);
        }
        try {
            if (Looper.myLooper() == null) Looper.prepare();
        } catch (Throwable ignored) {}
        String action = args[0];
        try {
            Object isms = getISms();
            if (isms == null) {
                System.err.println("ERR: ISms interface is null");
                System.exit(3);
            }
            Method sendM = findSendTextMethod(isms);
            if ("check".equals(action)) {
                int subId = (args.length >= 2) ? Integer.parseInt(args[1]) : 0;
                if (subId <= 0) subId = getDefaultSmsSubId();
                StringBuilder sig = new StringBuilder();
                if (sendM != null) {
                    sig.append(sendM.getName()).append("(");
                    Class<?>[] pt = sendM.getParameterTypes();
                    for (int i = 0; i < pt.length; i++) {
                        if (i > 0) sig.append(",");
                        sig.append(pt[i].getSimpleName());
                    }
                    sig.append(")");
                } else {
                    sig.append("NOT_FOUND");
                }
                System.out.println("OK|ISms ready subId=" + subId + " method=" + sig);
                System.exit(sendM != null ? 0 : 5);
            } else if ("send".equals(action)) {
                if (args.length < 4) {
                    System.err.println("ERR: Missing send args");
                    System.exit(2);
                }
                int subId = Integer.parseInt(args[1]);
                if (subId <= 0) subId = getDefaultSmsSubId();
                String dest = args[2].trim();
                String bodyHex = args[3].trim();
                if (dest.isEmpty() || !dest.matches("\\+?[0-9]{3,20}")) {
                    System.err.println("ERR: Invalid destination: " + dest);
                    System.exit(4);
                }
                String body = new String(hexToBytes(bodyHex), StandardCharsets.UTF_8);
                if (body.isEmpty()) {
                    System.err.println("ERR: Empty body");
                    System.exit(4);
                }
                if (sendM == null) {
                    System.err.println("ERR: sendTextForSubscriber not found on ISms");
                    System.exit(5);
                }
                int uid = Process.myUid();
                String callerPkg = (uid == 1000) ? "android"
                                 : (uid == 1001) ? "com.android.phone"
                                 : "com.android.shell";
                Class<?>[] pt = sendM.getParameterTypes();
                Object[] callArgs = new Object[pt.length];
                // Fill parameters cleanly for Android 11/12/13/14 variants
                if (pt.length == 10 && pt[2] == String.class && pt[3] == String.class && pt[5] == String.class) {
                    // (subId, pkg, attrTag, dest, scAddr, text, sentPI, delPI, persist, messageId)
                    callArgs[0] = subId;
                    callArgs[1] = callerPkg;
                    callArgs[2] = null;
                    callArgs[3] = dest;
                    callArgs[4] = null;
                    callArgs[5] = body;
                    callArgs[6] = null;
                    callArgs[7] = null;
                    callArgs[8] = Boolean.TRUE;
                    callArgs[9] = 0L;
                } else if (pt.length == 9 && pt[2] == String.class && pt[4] == String.class) {
                    // (subId, pkg, dest, scAddr, text, sentPI, delPI, persist, messageId)
                    callArgs[0] = subId;
                    callArgs[1] = callerPkg;
                    callArgs[2] = dest;
                    callArgs[3] = null;
                    callArgs[4] = body;
                    callArgs[5] = null;
                    callArgs[6] = null;
                    callArgs[7] = Boolean.TRUE;
                    callArgs[8] = 0L;
                } else if (pt.length == 8 && pt[2] == String.class && pt[4] == String.class) {
                    // (subId, pkg, dest, scAddr, text, sentPI, delPI, persist)
                    callArgs[0] = subId;
                    callArgs[1] = callerPkg;
                    callArgs[2] = dest;
                    callArgs[3] = null;
                    callArgs[4] = body;
                    callArgs[5] = null;
                    callArgs[6] = null;
                    callArgs[7] = Boolean.TRUE;
                } else {
                    System.err.println("ERR: Unsupported sendTextForSubscriber arity=" + pt.length);
                    System.exit(5);
                }
                sendM.invoke(isms, callArgs);
                System.out.println("OK|SMS sent via ISms subId=" + subId + " dest=" + dest + " chars=" + body.length());
                System.exit(0);
            } else {
                System.err.println("ERR: Unknown action: " + action);
                System.exit(2);
            }
        } catch (Throwable t) {
            Throwable c = (t.getCause() != null) ? t.getCause() : t;
            System.err.println("ERR: " + c.getClass().getSimpleName() + ": " + c.getMessage());
            c.printStackTrace(System.err);
            System.exit(1);
        }
    }
}
