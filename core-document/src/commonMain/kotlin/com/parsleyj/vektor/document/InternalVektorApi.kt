package com.parsleyj.vektor.document

/** Marks what the VeKTor modules share among themselves. It can change or go with any release. */
@RequiresOptIn(message = "Only for use between the VeKTor modules: it can change or go with any release.")
@Retention(AnnotationRetention.BINARY)
@Target(
    AnnotationTarget.CLASS,
    AnnotationTarget.FUNCTION,
    AnnotationTarget.PROPERTY,
    AnnotationTarget.CONSTRUCTOR,
    AnnotationTarget.TYPEALIAS,
)
public annotation class InternalVektorApi
