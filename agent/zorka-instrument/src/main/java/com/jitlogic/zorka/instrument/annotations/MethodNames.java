package com.jitlogic.zorka.instrument.annotations;

import com.jitlogic.zorka.api.AnnotatedMethod;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The names that expressions on one method can use, and the method as a warning shows it. */
final class MethodNames {

    private static final int ACC_STATIC = 0x0008;

    /** Names of the reference that win over a parameter of the same name, besides {@code arg1}, {@code arg2}, … */
    private static final Set<String> RESERVED =
        new HashSet<String>(Arrays.asList("arg", "self", "result", "error", "time"));

    /** Name to argument index as {@code Spy.fetchArg} takes it. */
    private final Map<String, Integer> args = new HashMap<String, Integer>();

    private final Set<String> onMethod;
    private final int parameters;
    private final boolean isVoid;
    private final String text;

    MethodNames(AnnotatedMethod method) {
        String descriptor = method.descriptor();
        List<String> types = new ArrayList<String>();
        int at = 1;
        while (descriptor.charAt(at) != ')') {
            int start = at;
            while (descriptor.charAt(at) == '[') {
                at++;
            }
            at = descriptor.charAt(at) == 'L' ? descriptor.indexOf(';', at) + 1 : at + 1;
            types.add(typeName(descriptor.substring(start, at)));
        }
        parameters = types.size();
        isVoid = descriptor.endsWith(")V");
        text = method.className() + "." + method.methodName() + "(" + String.join(", ", types) + ")";

        int first = (method.access() & ACC_STATIC) != 0 ? 0 : 1;
        for (int i = 0; i < parameters; i++) {
            String name = method.parameterName(i);
            if (name != null && !RESERVED.contains(name)) {
                args.put(name, first + i);
            }
        }
        for (int i = 0; i < parameters; i++) {
            args.put(argName(i), first + i);
        }
        if (first == 1) {
            args.put("self", 0);
        }

        onMethod = new HashSet<String>(args.keySet());
        onMethod.add("error");
        onMethod.add("time");
        if (!isVoid) {
            onMethod.add("result");
        }
    }

    private static String typeName(String descriptor) {
        int dims = descriptor.lastIndexOf('[') + 1;
        StringBuilder sb = new StringBuilder();
        char c = descriptor.charAt(dims);
        sb.append(c == 'L' ? descriptor.substring(dims + 1, descriptor.length() - 1).replace('/', '.')
            : c == 'Z' ? "boolean" : c == 'B' ? "byte" : c == 'C' ? "char" : c == 'S' ? "short" : c == 'I' ? "int"
            : c == 'J' ? "long" : c == 'F' ? "float" : "double");
        for (int i = 0; i < dims; i++) {
            sb.append("[]");
        }
        return sb.toString();
    }

    /** Name of a parameter by position (from 0) that is always there. */
    static String argName(int parameter) {
        return "arg" + (parameter + 1);
    }

    /** Known names; {@code arg} only on a parameter ({@code parameter} from 0, -1: on the method). */
    Set<String> known(int parameter) {
        if (parameter < 0) {
            return onMethod;
        }
        Set<String> ret = new HashSet<String>(onMethod);
        ret.add("arg");
        return ret;
    }

    /** Argument index of a name, null when it is none of a parameter or {@code self}. */
    Integer argument(String name) {
        return args.get(name);
    }

    int parameters() {
        return parameters;
    }

    boolean isVoid() {
        return isVoid;
    }

    /** Class, method and types of the parameters. */
    @Override
    public String toString() {
        return text;
    }
}
