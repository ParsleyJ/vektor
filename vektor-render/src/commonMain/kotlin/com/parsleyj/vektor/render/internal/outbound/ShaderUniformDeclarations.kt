package com.parsleyj.vektor.render.internal.outbound

internal class ShaderUniformDeclarations(
    private val types: Map<String, UniformType>,
) {
    internal fun hasFloats(
        name: String,
        count: Int,
    ): Boolean = count > 0 && types[name]?.floatCount == count

    internal fun hasInt(name: String): Boolean = types[name] == UniformType.INT

    internal fun hasShader(name: String): Boolean = types[name] == UniformType.SHADER
}

internal enum class UniformType(
    internal val floatCount: Int,
) {
    FLOAT(floatCount = 1),
    FLOAT2(floatCount = 2),
    FLOAT3(floatCount = 3),
    FLOAT4(floatCount = 4),
    INT(floatCount = 0),
    SHADER(floatCount = 0),
}

internal fun scanShaderUniforms(program: String): ShaderUniformDeclarations {
    val withoutComments = program.replace(regex = COMMENTS, replacement = COMMENT_REPLACEMENT)
    val types =
        STATEMENTS
            .findAll(input = withoutComments)
            .mapNotNull { statement ->
                if (statement.groupValues[TERMINATOR_GROUP] != SEMICOLON) {
                    return@mapNotNull null
                }
                val match =
                    DECLARATION.matchEntire(input = statement.groupValues[STATEMENT_GROUP].trim())
                        ?: return@mapNotNull null
                val type =
                    when (match.groupValues[TYPE_GROUP]) {
                        FLOAT, HALF -> UniformType.FLOAT
                        FLOAT2, HALF2 -> UniformType.FLOAT2
                        FLOAT3, HALF3 -> UniformType.FLOAT3
                        FLOAT4, HALF4 -> UniformType.FLOAT4
                        INT -> UniformType.INT
                        else -> UniformType.SHADER
                    }
                match.groupValues[NAME_GROUP] to type
            }.toMap()
    return ShaderUniformDeclarations(types = types)
}

private const val DECLARATION_PATTERN: String =
    """uniform\s+(float|half|float2|half2|float3|half3|float4|half4|int|shader)""" +
        """\s+([A-Za-z_]\w*)"""
private const val COMMENTS_PATTERN: String = """//[^\r\n]*|/\*[\s\S]*?(?:\*/|$)"""
private const val STATEMENTS_PATTERN: String = """([^;{}]*)([;{}])"""
private val DECLARATION: Regex = Regex(pattern = DECLARATION_PATTERN)
private val COMMENTS: Regex = Regex(pattern = COMMENTS_PATTERN)
private val STATEMENTS: Regex = Regex(pattern = STATEMENTS_PATTERN)
private const val COMMENT_REPLACEMENT: String = " "
private const val SEMICOLON: String = ";"
private const val STATEMENT_GROUP: Int = 1
private const val TERMINATOR_GROUP: Int = 2
private const val TYPE_GROUP: Int = 1
private const val NAME_GROUP: Int = 2
private const val FLOAT: String = "float"
private const val HALF: String = "half"
private const val FLOAT2: String = "float2"
private const val HALF2: String = "half2"
private const val FLOAT3: String = "float3"
private const val HALF3: String = "half3"
private const val FLOAT4: String = "float4"
private const val HALF4: String = "half4"
private const val INT: String = "int"
