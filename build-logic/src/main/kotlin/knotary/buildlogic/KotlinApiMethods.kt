package knotary.buildlogic

import org.objectweb.asm.AnnotationVisitor
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.Opcodes
import kotlin.metadata.ClassKind
import kotlin.metadata.KmClass
import kotlin.metadata.KmClassifier
import kotlin.metadata.KmConstructor
import kotlin.metadata.KmDeclarationContainer
import kotlin.metadata.KmFunction
import kotlin.metadata.KmPackage
import kotlin.metadata.KmProperty
import kotlin.metadata.KmType
import kotlin.metadata.KmTypeAlias
import kotlin.metadata.Visibility
import kotlin.metadata.jvm.KotlinClassMetadata
import kotlin.metadata.jvm.fieldSignature
import kotlin.metadata.jvm.getterSignature
import kotlin.metadata.jvm.setterSignature
import kotlin.metadata.jvm.signature
import kotlin.metadata.kind
import kotlin.metadata.visibility

/** Kotlin visibility and JVM method signatures, or null for a Java class. */
internal data class KotlinApiMethods(
    val visible: Boolean,
    val methods: Set<String>,
    val types: Set<String>,
    val hiddenFields: Set<String> = emptySet(),
    val companion: Boolean = false,
)

internal fun kotlinApiMethods(bytes: ByteArray): KotlinApiMethods? {
    val annotation = MetadataReader()
    ClassReader(bytes).accept(
        object : ClassVisitor(Opcodes.ASM9) {
            override fun visitAnnotation(
                descriptor: String,
                visible: Boolean,
            ): AnnotationVisitor? =
                if (descriptor == "Lkotlin/Metadata;") {
                    annotation
                } else {
                    null
                }
        },
        ClassReader.SKIP_CODE or ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES,
    )
    val metadata = annotation.read() ?: return null
    val declarations =
        when (metadata) {
            is KotlinClassMetadata.Class -> metadata.kmClass

            is KotlinClassMetadata.FileFacade -> metadata.kmPackage

            is KotlinClassMetadata.MultiFileClassPart -> metadata.kmPackage

            is KotlinClassMetadata.MultiFileClassFacade,
            is KotlinClassMetadata.SyntheticClass,
            is KotlinClassMetadata.Unknown,
            -> return KotlinApiMethods(visible = false, methods = emptySet(), types = emptySet())
        }
    val methods = declarations.publicMethods().toMutableSet()
    if (metadata is KotlinClassMetadata.Class && metadata.kmClass.visibility.isApi()) {
        metadata.kmClass.constructors.filter { it.visibility.isApi() }.mapNotNullTo(destination = methods) {
            it.signature?.let { signature -> signature.name + signature.descriptor }
        }
    }
    val visible = metadata !is KotlinClassMetadata.Class || metadata.kmClass.visibility.isApi()
    val types = mutableSetOf<String>()
    if (visible) {
        declarations.publicTypes().forEach { types.addMetadataType(type = it) }
        declarations.publicTypeAliases().forEach { types.addMetadataType(type = it.expandedType) }
        if (metadata is KotlinClassMetadata.Class) {
            types.addMetadataTypes(types = metadata.kmClass.types())
        }
    }
    val hiddenFields =
        declarations.properties
            .filterNot { it.visibility.isApi() }
            .mapNotNull { it.fieldSignature?.name }
            .toSet()
    return KotlinApiMethods(
        visible = visible,
        methods = methods,
        types = types,
        hiddenFields = hiddenFields,
        companion = metadata is KotlinClassMetadata.Class && metadata.kmClass.kind == ClassKind.COMPANION_OBJECT,
    )
}

private fun KmDeclarationContainer.publicTypes(): List<KmType> {
    val result = mutableListOf<KmType>()
    functions.filter { it.visibility.isApi() }.forEach { result.addAll(elements = it.types()) }
    properties.filter { it.visibility.isApi() }.forEach { result.addAll(elements = it.types()) }
    return result
}

private fun KmDeclarationContainer.publicTypeAliases(): List<KmTypeAlias> {
    val typeAliases =
        when (this) {
            is KmClass -> this.typeAliases
            is KmPackage -> this.typeAliases
            else -> emptyList()
        }
    return typeAliases.filter { it.visibility.isApi() }
}

private fun KmClass.types(): List<KmType> {
    val result = mutableListOf<KmType>()
    result.addAll(elements = supertypes)
    result.addAll(elements = typeParameters.flatMap { it.upperBounds })
    constructors.filter { it.visibility.isApi() }.forEach { result.addAll(elements = it.types()) }
    return result
}

private fun KmConstructor.types(): List<KmType> = valueParameters.map { it.type }

private fun KmFunction.types(): List<KmType> =
    listOfNotNull(receiverParameterType, returnType) +
        valueParameters.map { it.type } +
        typeParameters.flatMap { it.upperBounds }

private fun KmProperty.types(): List<KmType> =
    listOfNotNull(receiverParameterType, returnType) +
        typeParameters.flatMap { it.upperBounds }

private fun MutableSet<String>.addMetadataTypes(types: List<KmType>) {
    types.forEach { addMetadataType(type = it) }
}

private fun MutableSet<String>.addMetadataType(type: KmType) {
    when (val classifier = type.classifier) {
        is KmClassifier.Class -> add(element = classifier.name.replace(oldChar = '.', newChar = '$'))
        is KmClassifier.TypeAlias -> Unit
        is KmClassifier.TypeParameter -> Unit
    }
    type.arguments.mapNotNull { it.type }.forEach { addMetadataType(type = it) }
    type.outerType?.let { addMetadataType(type = it) }
    type.abbreviatedType?.let { addMetadataType(type = it) }
    type.flexibleTypeUpperBound?.type?.let { addMetadataType(type = it) }
}

private fun KmDeclarationContainer.publicMethods(): Set<String> {
    val result = mutableSetOf<String>()
    functions.filter { it.visibility.isApi() }.mapNotNullTo(destination = result) {
        it.signature?.let { signature -> signature.name + signature.descriptor }
    }
    properties.filter { it.visibility.isApi() }.forEach { property ->
        listOfNotNull(property.getterSignature, property.setterSignature).forEach {
            result.add(element = it.name + it.descriptor)
        }
    }
    return result
}

private fun Visibility.isApi(): Boolean = this == Visibility.PUBLIC || this == Visibility.PROTECTED

private class MetadataReader : AnnotationVisitor(Opcodes.ASM9) {
    private var present = false
    private var kind = 1
    private var version = intArrayOf()
    private val data1 = mutableListOf<String>()
    private val data2 = mutableListOf<String>()
    private var extraString = ""
    private var packageName = ""
    private var extraInt = 0

    override fun visit(
        name: String,
        value: Any,
    ) {
        present = true
        when (name) {
            "k" -> kind = requireNotNull(value = value as? Int)
            "mv" -> version = requireNotNull(value = value as? IntArray)
            "xs" -> extraString = requireNotNull(value = value as? String)
            "pn" -> packageName = requireNotNull(value = value as? String)
            "xi" -> extraInt = requireNotNull(value = value as? Int)
        }
    }

    override fun visitArray(name: String): AnnotationVisitor {
        present = true
        val target =
            if (name == "d1") {
                data1
            } else {
                data2
            }
        return object : AnnotationVisitor(Opcodes.ASM9) {
            override fun visit(
                name: String?,
                value: Any,
            ) {
                target.add(element = requireNotNull(value = value as? String))
            }
        }
    }

    fun read(): KotlinClassMetadata? {
        if (!present) {
            return null
        }
        return KotlinClassMetadata.readLenient(
            annotationData =
                Metadata(
                    kind = kind,
                    metadataVersion = version,
                    data1 = data1.toTypedArray(),
                    data2 = data2.toTypedArray(),
                    extraString = extraString,
                    packageName = packageName,
                    extraInt = extraInt,
                ),
        )
    }
}
