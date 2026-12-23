/*
 * Copyright (C) 2026 Brian Lantz
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
 * PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <https://www.gnu.org/licenses/>.
 */
package net.blantz.apicompat;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.FieldModel;
import java.lang.classfile.Instruction;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.InnerClassInfo;
import java.lang.classfile.attribute.InnerClassesAttribute;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.TypeCheckInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.jspecify.annotations.Nullable;

/**
 * Reads a library's public API from its class files: a jar, or a folder of classes.
 *
 * <p>Only public and protected types and members are kept, since only they can be linked to from
 * outside the library's packages. Compiler-made members (bridges, lambda bodies) are left out.
 */
final class ApiReader {

  private static final String CLASS = ".class";
  private static final int LARGEST_CLASS = 16 * 1024 * 1024;
  private static final int VISIBLE = ClassFile.ACC_PUBLIC | ClassFile.ACC_PROTECTED;

  private ApiReader() {}

  /**
   * Reads the API of everything in the given places.
   *
   * @param places jars and folders of classes
   * @return the public and protected types by full name, sorted
   * @throws ApiCompatException when a place cannot be read or holds a broken class file
   */
  static Map<String, ApiType> read(final List<Path> places) {
    final Map<String, ApiType> types = new TreeMap<>();
    for (final Path place : places) {
      try {
        if (Files.isDirectory(place)) {
          folder(place, types);
        } else {
          jar(place, types);
        }
      } catch (IOException e) {
        throw new ApiCompatException("Could not read the classes in " + place, e);
      }
    }
    return types;
  }

  private static void folder(final Path folder, final Map<String, ApiType> types)
      throws IOException {
    final List<Path> files;
    try (Stream<Path> walk = Files.walk(folder)) {
      files = walk.filter(p -> wanted(p.getFileName().toString())).sorted().toList();
    }
    for (final Path file : files) {
      add(types, file.toString(), Files.readAllBytes(file));
    }
  }

  private static void jar(final Path jar, final Map<String, ApiType> types) throws IOException {
    try (ZipFile zip = new ZipFile(jar.toFile())) {
      final Enumeration<? extends ZipEntry> entries = zip.entries();
      while (entries.hasMoreElements()) {
        final ZipEntry entry = entries.nextElement();
        final String name = entry.getName();
        // META-INF/versions holds copies of classes for newer Java releases: the base copy counts.
        if (!name.startsWith("META-INF/") && wanted(name.substring(name.lastIndexOf('/') + 1))) {
          try (InputStream in = zip.getInputStream(entry)) {
            add(types, jar + "!" + name, in.readNBytes(LARGEST_CLASS));
          }
        }
      }
    }
  }

  private static boolean wanted(final String fileName) {
    return fileName.endsWith(CLASS)
        && !"module-info.class".equals(fileName)
        && !"package-info.class".equals(fileName);
  }

  private static void add(final Map<String, ApiType> types, final String from, final byte[] bytes) {
    final ApiType type;
    try {
      type = type(bytes);
    } catch (IllegalArgumentException e) {
      throw new ApiCompatException(
          "Not a class file Java " + Runtime.version().feature() + " can read: " + from, e);
    }
    if (type != null) {
      types.put(type.name(), type);
    }
  }

  /**
   * Reads one class file.
   *
   * @param bytes the class file
   * @return the type, or {@code null} when it is neither public nor protected
   * @throws IllegalArgumentException when the bytes are not a class file
   */
  static @Nullable ApiType type(final byte[] bytes) {
    final ClassModel model = ClassFile.of().parse(bytes);
    final String internal = model.thisClass().asInternalName();
    int flags = model.flags().flagsMask();
    // A nested class's own flags say public where source says protected, and package where it
    // says private: the InnerClasses entry has what was written.
    for (final InnerClassInfo info :
        model
            .findAttribute(Attributes.innerClasses())
            .map(InnerClassesAttribute::classes)
            .orElse(List.of())) {
      if (info.innerClass().asInternalName().equals(internal)) {
        flags = info.flagsMask();
      }
    }
    ApiType type = null;
    if (has(flags, VISIBLE) && !has(flags, ClassFile.ACC_SYNTHETIC)) {
      final boolean isInterface = has(flags, ClassFile.ACC_INTERFACE);
      final Set<String> mods = mods(flags);
      if (isInterface) {
        mods.remove("abstract");
      }
      final List<String> supers = new ArrayList<>();
      model
          .superclass()
          .map(ApiReader::dotted)
          .filter(name -> !"java.lang.Object".equals(name))
          .ifPresent(supers::add);
      model.interfaces().forEach(entry -> supers.add(dotted(entry)));
      final Map<String, ApiMember> members = new TreeMap<>();
      for (final FieldModel field : model.fields()) {
        keep(members, field(field));
      }
      for (final MethodModel method : model.methods()) {
        keep(members, method(method, dotted(model.thisClass()), isInterface));
      }
      type = new ApiType(dotted(model.thisClass()), kind(flags), mods, supers, members);
    }
    return type;
  }

  private static void keep(final Map<String, ApiMember> members, final @Nullable ApiMember member) {
    if (member != null) {
      members.put(member.key(), member);
    }
  }

  private static boolean has(final int flags, final int mask) {
    return (flags & mask) != 0;
  }

  private static String dotted(final ClassEntry entry) {
    return entry.asInternalName().replace('/', '.');
  }

  private static String kind(final int flags) {
    final String kind;
    if (has(flags, ClassFile.ACC_ANNOTATION)) {
      kind = "annotation";
    } else if (has(flags, ClassFile.ACC_INTERFACE)) {
      kind = "interface";
    } else if (has(flags, ClassFile.ACC_ENUM)) {
      kind = "enum";
    } else {
      kind = "class";
    }
    return kind;
  }

  private static Set<String> mods(final int flags) {
    final Set<String> mods = new LinkedHashSet<>();
    final Map<Integer, String> names = new TreeMap<>();
    names.put(ClassFile.ACC_PUBLIC, "public");
    names.put(ClassFile.ACC_PROTECTED, "protected");
    names.put(ClassFile.ACC_STATIC, "static");
    names.put(ClassFile.ACC_FINAL, "final");
    names.put(ClassFile.ACC_ABSTRACT, "abstract");
    names.forEach(
        (mask, name) -> {
          if (has(flags, mask)) {
            mods.add(name);
          }
        });
    return mods;
  }

  private static @Nullable ApiMember field(final FieldModel field) {
    final int flags = field.flags().flagsMask();
    ApiMember member = null;
    if (has(flags, VISIBLE) && !has(flags, ClassFile.ACC_SYNTHETIC)) {
      final Set<String> mods = mods(flags);
      final String name = field.fieldName().stringValue();
      final String constant =
          field
              .findAttribute(Attributes.constantValue())
              .map(a -> literal(a.constant().constantValue()))
              .orElse(null);
      final String declaration =
          String.join(" ", mods)
              + " "
              + typeName(field.fieldTypeSymbol())
              + " "
              + name
              + (constant == null ? "" : " = " + constant);
      member =
          new ApiMember(
              name,
              field.fieldType().stringValue(),
              declaration,
              mods,
              false,
              List.of(),
              constant,
              null,
              field
                  .findAttribute(Attributes.signature())
                  .map(a -> a.signature().stringValue())
                  .orElse(null));
    }
    return member;
  }

  private static String literal(final Object value) {
    return value instanceof String text ? '"' + text + '"' : String.valueOf(value);
  }

  private static @Nullable ApiMember method(
      final MethodModel method, final String owner, final boolean inInterface) {
    final int flags = method.flags().flagsMask();
    final String name = method.methodName().stringValue();
    ApiMember member = null;
    if (has(flags, VISIBLE) && !has(flags, ClassFile.ACC_SYNTHETIC) && !"<clinit>".equals(name)) {
      final Set<String> mods = mods(flags);
      if (inInterface && !mods.contains("abstract") && !mods.contains("static")) {
        mods.add("default");
      }
      final List<String> thrown =
          method
              .findAttribute(Attributes.exceptions())
              .map(a -> a.exceptions().stream().map(ApiReader::dotted).sorted().toList())
              .orElse(List.of());
      final MethodTypeDesc type = method.methodTypeSymbol();
      final String declaration =
          String.join(" ", mods)
              + " "
              + ("<init>".equals(name) ? owner : typeName(type.returnType()) + " " + name)
              + type.parameterList().stream()
                  .map(ApiReader::typeName)
                  .collect(Collectors.joining(", ", "(", ")"))
              + (thrown.isEmpty() ? "" : " throws " + String.join(", ", thrown));
      member =
          new ApiMember(
              name,
              method.methodType().stringValue(),
              declaration,
              mods,
              true,
              thrown,
              null,
              method.code().map(ApiReader::fingerprint).orElse(null),
              method
                  .findAttribute(Attributes.signature())
                  .map(a -> a.signature().stringValue())
                  .orElse(null));
    }
    return member;
  }

  /**
   * A type's name as source writes it.
   *
   * @param type the type
   * @return the full name, an array's with brackets
   */
  static String typeName(final ClassDesc type) {
    final String name;
    if (type.isArray()) {
      name = typeName(type.componentType()) + "[]";
    } else if (type.isPrimitive() || type.packageName().isEmpty()) {
      name = type.displayName();
    } else {
      name = type.packageName() + "." + type.displayName();
    }
    return name;
  }

  /**
   * A short value that changes when a method's instructions do. Constant-pool positions and the
   * numbers javac gives lambda bodies are left out: they move when anything else in the class
   * changes.
   */
  private static String fingerprint(final CodeModel code) {
    final StringBuilder text = new StringBuilder();
    for (final CodeElement element : code) {
      if (element instanceof Instruction instruction) {
        text.append(instruction.opcode()).append(' ').append(operand(instruction)).append('\n');
      }
    }
    return Integer.toHexString(text.toString().hashCode()) + "/" + text.length();
  }

  private static String operand(final Instruction instruction) {
    return switch (instruction) {
      case FieldInstruction f ->
          f.owner().asInternalName() + "." + f.name().stringValue() + ":" + f.type().stringValue();
      case InvokeInstruction i ->
          i.owner().asInternalName() + "." + i.name().stringValue() + i.type().stringValue();
      case InvokeDynamicInstruction d ->
          (d.name().stringValue() + d.type().stringValue() + d.bootstrapArgs())
              .replaceAll("lambda\\$(\\w+)\\$\\d+", "lambda\\$$1");
      case ConstantInstruction c -> String.valueOf(c.constantValue());
      case TypeCheckInstruction t -> t.type().asInternalName();
      default -> "";
    };
  }
}
