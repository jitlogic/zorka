package com.jitlogic.zorka.core.spy;

import com.jitlogic.zorka.api.AnnotationData;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the {@link AnnotationData} of one annotation from its visit, or the list of one array member. Values are
 * plain JDK objects: no class is loaded and nothing refers to ASM.
 */
final class AnnotationValues extends AnnotationVisitor {

    /** Members of an annotation; null while an array is read. */
    private final Map<String, Object> members;

    /** Elements of an array; null while an annotation is read. */
    private final List<Object> elements;

    private AnnotationValues(Map<String, Object> members, List<Object> elements) {
        super(Opcodes.ASM9);
        this.members = members;
        this.elements = elements;
    }

    /**
     * @param desc descriptor of the annotation type
     * @param dst  gets the annotation at once; its values are there when the returned visitor has been driven
     */
    static AnnotationVisitor into(String desc, List<AnnotationData> dst) {
        Map<String, Object> members = new LinkedHashMap<String, Object>();
        dst.add(new Data(desc, members));
        return new AnnotationValues(members, null);
    }

    private void put(String name, Object value) {
        if (members != null) {
            members.put(name, value);
        } else {
            elements.add(value);
        }
    }

    @Override
    public void visit(String name, Object value) {
        if (value instanceof Type) {
            put(name, ((Type) value).getClassName());
        } else if (value.getClass().isArray()) {
            int length = Array.getLength(value);
            List<Object> list = new ArrayList<Object>(length);
            for (int i = 0; i < length; i++) {
                list.add(Array.get(value, i));
            }
            put(name, Collections.unmodifiableList(list));
        } else {
            put(name, value);
        }
    }

    @Override
    public void visitEnum(String name, String descriptor, String value) {
        put(name, value);
    }

    @Override
    public AnnotationVisitor visitAnnotation(String name, String descriptor) {
        Map<String, Object> nested = new LinkedHashMap<String, Object>();
        put(name, new Data(descriptor, nested));
        return new AnnotationValues(nested, null);
    }

    @Override
    public AnnotationVisitor visitArray(String name) {
        List<Object> list = new ArrayList<Object>();
        put(name, Collections.unmodifiableList(list));
        return new AnnotationValues(null, list);
    }

    private static final class Data implements AnnotationData {

        private final String type;
        private final Map<String, Object> values;

        Data(String desc, Map<String, Object> values) {
            this.type = Type.getType(desc).getClassName();
            this.values = Collections.unmodifiableMap(values);
        }

        @Override
        public String type() {
            return type;
        }

        @Override
        public Map<String, Object> values() {
            return values;
        }

        @Override
        public String toString() {
            return "@" + type + values;
        }
    }
}
