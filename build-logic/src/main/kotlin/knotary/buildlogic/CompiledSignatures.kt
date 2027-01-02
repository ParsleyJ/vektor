package knotary.buildlogic

import org.objectweb.asm.AnnotationVisitor
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.FieldVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import org.objectweb.asm.signature.SignatureReader
import org.objectweb.asm.signature.SignatureVisitor
import java.io.File
import java.util.jar.JarFile
import java.util.jar.JarInputStream

/** Every class name in [file] (a class directory or a jar), in ASM internal form (`layout/PaddingValues`). */
internal fun classNames(file: File): Set<String> =
    when {
        file.isDirectory ->
            file
                .walkTopDown()
                .filter { it.isFile && it.extension == "class" }
                .map { it.relativeTo(base = file).invariantSeparatorsPath.removeSuffix(suffix = ".class") }
                .toSet()

        file.isFile && file.extension == "jar" ->
            JarFile(file).use { jar ->
                jar
                    .entries()
                    .asSequence()
                    .filter { !it.isDirectory && it.name.endsWith(suffix = ".class") }
                    .map { it.name.removeSuffix(suffix = ".class") }
                    .toSet()
            }

        file.isFile && file.extension == "aar" ->
            JarFile(file).use { aar ->
                val entry = aar.getJarEntry("classes.jar") ?: return@use emptySet()
                JarInputStream(aar.getInputStream(entry)).use { jar ->
                    generateSequence { jar.nextJarEntry }
                        .filter { !it.isDirectory && it.name.endsWith(suffix = ".class") }
                        .map { it.name.removeSuffix(suffix = ".class") }
                        .toSet()
                }
            }

        else -> emptySet()
    }

/** Package names of the classes in [files], as source code writes them (`com.example.layout`). */
internal fun packagesOf(files: Collection<File>): Set<String> =
    files
        .flatMap { classNames(file = it) }
        .map {
            it
                .substringBeforeLast(
                    delimiter = '/',
                    missingDelimiterValue = "",
                ).replace(oldChar = '/', newChar = '.')
        }.filter { it.isNotEmpty() }
        .toSet()

/**
 * Types in the compiled public API of [file]: Kotlin metadata for public/protected Kotlin declarations, and ASM for
 * annotations, plain Java public signatures and JVM generic signatures.
 */
internal fun signatureTypes(file: File): Set<String> {
    val result = mutableSetOf<String>()
    val classes = mutableListOf<ByteArray>()
    forEachClass(file = file) { bytes ->
        classes.add(element = bytes)
    }
    val companionFields = mutableMapOf<String, Set<String>>()
    classes.forEach { bytes ->
        val metadata = kotlinApiMethods(bytes = bytes)
        if (metadata?.companion == true) {
            companionFields[ClassReader(bytes).className.substringBeforeLast(delimiter = '$')] = metadata.hiddenFields
        }
    }
    classes.forEach { bytes ->
        val hidden = companionFields[ClassReader(bytes).className].orEmpty()
        result.addAll(elements = signatureTypesOfClass(bytes = bytes, companionFields = hidden))
    }
    return result
}

private fun forEachClass(
    file: File,
    action: (ByteArray) -> Unit,
) {
    when {
        file.isDirectory ->
            file
                .walkTopDown()
                .filter { it.isFile && it.extension == "class" }
                .forEach { action(it.readBytes()) }

        file.isFile && file.extension == "jar" ->
            JarFile(file).use { jar ->
                jar
                    .entries()
                    .asSequence()
                    .filter { !it.isDirectory && it.name.endsWith(suffix = ".class") }
                    .forEach { entry ->
                        jar.getInputStream(entry).use { input -> action(input.readBytes()) }
                    }
            }

        else -> Unit
    }
}

private fun signatureTypesOfClass(
    bytes: ByteArray,
    companionFields: Set<String>,
): Set<String> {
    val result = mutableSetOf<String>()
    val kotlinMethods = kotlinApiMethods(bytes = bytes)
    kotlinMethods?.types?.let { result.addAll(elements = it) }
    ClassReader(bytes).accept(
        object : ClassVisitor(Opcodes.ASM9) {
            private var visible = false

            override fun visit(
                version: Int,
                access: Int,
                name: String,
                signature: String?,
                superName: String?,
                interfaces: Array<out String>?,
            ) {
                visible = access and (Opcodes.ACC_PUBLIC or Opcodes.ACC_PROTECTED) != 0 &&
                    kotlinMethods?.visible != false
                if (!visible) {
                    return
                }
                superName?.let { result.add(element = it) }
                interfaces?.let { result.addAll(elements = it) }
                signature?.let { result.addSignature(signature = it, typeOnly = false) }
            }

            override fun visitAnnotation(
                descriptor: String,
                visible: Boolean,
            ): AnnotationVisitor? =
                if (this.visible) {
                    AnnotationTypes(descriptor = descriptor, result = result)
                } else {
                    null
                }

            override fun visitField(
                access: Int,
                name: String,
                descriptor: String,
                signature: String?,
                value: Any?,
            ): FieldVisitor? {
                val fieldVisible =
                    visible && access and (Opcodes.ACC_PUBLIC or Opcodes.ACC_PROTECTED) != 0 &&
                        name !in kotlinMethods?.hiddenFields.orEmpty() && name !in companionFields
                if (!fieldVisible) {
                    return null
                }
                result.addType(type = Type.getType(descriptor))
                signature?.let { result.addSignature(signature = it, typeOnly = true) }
                return object : FieldVisitor(Opcodes.ASM9) {
                    override fun visitAnnotation(
                        annotationDescriptor: String,
                        visible: Boolean,
                    ): AnnotationVisitor = AnnotationTypes(descriptor = annotationDescriptor, result = result)
                }
            }

            override fun visitMethod(
                access: Int,
                name: String,
                descriptor: String,
                signature: String?,
                exceptions: Array<out String>?,
            ): MethodVisitor? {
                val methodVisible =
                    visible &&
                        access and (Opcodes.ACC_PUBLIC or Opcodes.ACC_PROTECTED) != 0 &&
                        (
                            kotlinMethods == null ||
                                (
                                    kotlinMethods.visible &&
                                        name + descriptor in kotlinMethods.methods
                                )
                        )
                if (!methodVisible) {
                    return null
                }
                Type.getArgumentTypes(descriptor).forEach { result.addType(type = it) }
                result.addType(type = Type.getReturnType(descriptor))
                signature?.let { result.addSignature(signature = it, typeOnly = false) }
                exceptions?.let { result.addAll(elements = it) }
                return object : MethodVisitor(Opcodes.ASM9) {
                    override fun visitAnnotation(
                        annotationDescriptor: String,
                        visible: Boolean,
                    ): AnnotationVisitor = AnnotationTypes(descriptor = annotationDescriptor, result = result)

                    override fun visitParameterAnnotation(
                        parameter: Int,
                        annotationDescriptor: String,
                        visible: Boolean,
                    ): AnnotationVisitor = AnnotationTypes(descriptor = annotationDescriptor, result = result)
                }
            }
        },
        ClassReader.SKIP_CODE or ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES,
    )
    return result
}

private class AnnotationTypes(
    descriptor: String,
    private val result: MutableSet<String>,
) : AnnotationVisitor(Opcodes.ASM9) {
    init {
        result.addType(type = Type.getType(descriptor))
    }

    override fun visitAnnotation(
        name: String?,
        descriptor: String,
    ): AnnotationVisitor = AnnotationTypes(descriptor = descriptor, result = result)

    override fun visitEnum(
        name: String?,
        descriptor: String,
        value: String?,
    ) {
        result.addType(type = Type.getType(descriptor))
    }

    override fun visit(
        name: String?,
        value: Any?,
    ) {
        when (value) {
            is Type -> result.addType(type = value)
            is Array<*> -> value.filterIsInstance<Type>().forEach { result.addType(type = it) }
            else -> Unit
        }
    }
}

private fun MutableSet<String>.addSignature(
    signature: String,
    typeOnly: Boolean,
) {
    val visitor =
        object : SignatureVisitor(Opcodes.ASM9) {
            override fun visitClassType(className: String) {
                add(element = className)
            }
        }
    if (typeOnly) {
        SignatureReader(signature).acceptType(visitor)
    } else {
        SignatureReader(signature).accept(visitor)
    }
}

internal fun MutableSet<String>.addType(type: Type) {
    when (type.sort) {
        Type.ARRAY -> addType(type = type.elementType)
        Type.OBJECT -> add(element = type.internalName)
        else -> Unit
    }
}
