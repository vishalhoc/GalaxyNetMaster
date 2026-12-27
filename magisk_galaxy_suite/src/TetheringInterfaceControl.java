import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class TetheringInterfaceControl {
    private TetheringInterfaceControl() {}

    public static void main(String[] args) {
        try {
            if (args.length < 1 || args.length > 2) {
                throw new IllegalArgumentException("usage: probe | tether|untether|virtual-start|virtual-stop <interface>");
            }

            String action = args[0];
            if (!action.equals("probe") && !action.equals("tether") && !action.equals("untether")
                    && !action.equals("virtual-start") && !action.equals("virtual-stop")) {
                throw new IllegalArgumentException("unsupported action");
            }
            if (action.equals("probe") ? args.length != 1 : args.length != 2) {
                throw new IllegalArgumentException("wrong number of arguments");
            }
            if (!action.equals("probe") && !args[1].matches("[A-Za-z0-9_.-]{1,15}")) {
                throw new IllegalArgumentException("invalid interface name");
            }

            Class.forName("android.os.Looper").getMethod("prepareMainLooper").invoke(null);
            Class<?> activityThreadClass = Class.forName("android.app.ActivityThread");
            Method systemMain = activityThreadClass.getDeclaredMethod("systemMain");
            systemMain.setAccessible(true);
            Object activityThread = systemMain.invoke(null);

            Method getSystemContext = activityThreadClass.getDeclaredMethod("getSystemContext");
            getSystemContext.setAccessible(true);
            Object context = getSystemContext.invoke(activityThread);
            String packageName = (String) context.getClass().getMethod("getOpPackageName").invoke(context);
            if (!"android".equals(packageName)) {
                throw new SecurityException("system tethering calls require the android package context");
            }
            Object manager = context.getClass().getMethod("getSystemService", String.class)
                    .invoke(context, "tethering");

            if (manager == null) throw new IllegalStateException("TetheringManager unavailable");
            System.out.println("CALLER_PACKAGE=" + packageName);
            System.out.println("MANAGER_CLASS=" + manager.getClass().getName());
            if (action.equals("probe")) return;

            if (action.equals("virtual-start") || action.equals("virtual-stop")) {
                runVirtualTetherAction(manager, action, args[1]);
                return;
            }

            Method operation = manager.getClass().getMethod(action, String.class);
            int result = (Integer) operation.invoke(manager, args[1]);
            System.out.println("RESULT|" + action + "|" + args[1] + "|" + result);
            if (result != 0) System.exit(1);
        } catch (InvocationTargetException exception) {
            Throwable cause = exception.getCause() == null ? exception : exception.getCause();
            System.err.println("ERROR|" + cause.getClass().getName() + "|" + cause.getMessage());
            cause.printStackTrace();
            System.exit(1);
        } catch (Throwable throwable) {
            System.err.println("ERROR|" + throwable.getClass().getName() + "|" + throwable.getMessage());
            throwable.printStackTrace();
            System.exit(1);
        }
    }

    private static void runVirtualTetherAction(Object manager, String action, String interfaceName)
            throws Exception {
        Class<?> managerType = Class.forName("android.net.TetheringManager");
        int virtualType = managerType.getField("TETHERING_VIRTUAL").getInt(null);
        int globalScope = managerType.getField("CONNECTIVITY_SCOPE_GLOBAL").getInt(null);
        Class<?> builderType = Class.forName(
                "android.net.TetheringManager$TetheringRequest$Builder");
        Object builder = builderType.getConstructor(int.class).newInstance(virtualType);
        builderType.getMethod("setInterfaceName", String.class).invoke(builder, interfaceName);
        builderType.getMethod("setConnectivityScope", int.class).invoke(builder, globalScope);
        Object request = builderType.getMethod("build").invoke(builder);

        boolean starting = action.equals("virtual-start");
        String callbackClassName = starting
                ? "android.net.TetheringManager$StartTetheringCallback"
                : "android.net.TetheringManager$StopTetheringCallback";
        Class<?> callbackType = Class.forName(callbackClassName);
        Class<?> requestType = Class.forName("android.net.TetheringManager$TetheringRequest");
        if (!starting) {
            Method stopOperation = managerType.getMethod("stopTethering", int.class);
            stopOperation.invoke(manager, virtualType);
            System.out.println("RESULT|" + action + "|" + interfaceName + "|0");
            return;
        }
        Method operation = managerType.getMethod(
                "startTethering",
                requestType, Executor.class, callbackType);
        CountDownLatch callbackLatch = new CountDownLatch(1);
        AtomicInteger callbackResult = new AtomicInteger(Integer.MIN_VALUE);
        InvocationHandler callbackHandler = new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] arguments) {
                String methodName = method.getName();
                if (method.getDeclaringClass() == Object.class) {
                    if (methodName.equals("toString")) return "GNMVirtualTetheringCallback";
                    if (methodName.equals("hashCode")) return System.identityHashCode(proxy);
                    if (methodName.equals("equals")) return proxy == arguments[0];
                }
                if (methodName.equals("onTetheringStarted")) {
                    callbackResult.set(0);
                    callbackLatch.countDown();
                } else if (methodName.equals("onTetheringFailed")) {
                    callbackResult.set((Integer) arguments[0]);
                    callbackLatch.countDown();
                }
                return null;
            }
        };
        Object callback = Proxy.newProxyInstance(
                callbackType.getClassLoader(), new Class<?>[] { callbackType }, callbackHandler);
        Executor directExecutor = new Executor() {
            @Override
            public void execute(Runnable command) {
                command.run();
            }
        };
        operation.invoke(manager, request, directExecutor, callback);
        if (!callbackLatch.await(30, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Android Tethering callback timed out for " + interfaceName);
        }
        int result = callbackResult.get();
        System.out.println("RESULT|" + action + "|" + interfaceName + "|" + result);
        if (result != 0) System.exit(1);
    }
}
