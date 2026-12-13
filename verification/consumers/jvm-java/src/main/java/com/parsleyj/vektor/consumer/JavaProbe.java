package com.parsleyj.vektor.consumer;

import com.parsleyj.vektor.Build;
import com.parsleyj.vektor.VektorParser;
import com.parsleyj.vektor.core.SvgWriteResult;
import com.parsleyj.vektor.core.SvgWriterKt;
import com.parsleyj.vektor.core.VektorPipeline;
import com.parsleyj.vektor.core.geometry.Affine;
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio;
import com.parsleyj.vektor.core.geometry.Rect;
import com.parsleyj.vektor.core.model.SvgCircle;
import com.parsleyj.vektor.core.model.SvgDocument;
import com.parsleyj.vektor.core.model.SvgNode;
import com.parsleyj.vektor.core.model.SvgRect;
import com.parsleyj.vektor.core.model.SvgSvg;
import com.parsleyj.vektor.core.projection.Renderable;
import com.parsleyj.vektor.core.style.Style;
import com.parsleyj.vektor.parser.CssPolicy;
import com.parsleyj.vektor.parser.ParseResult;
import com.parsleyj.vektor.parser.UnknownPolicy;
import com.parsleyj.vektor.parser.UnsupportedFeaturesKt;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import kotlin.Unit;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlinx.collections.immutable.ExtensionsKt;
import kotlinx.collections.immutable.ImmutableList;
import kotlinx.coroutines.BuildersKt;

/** Java view of the public API: no default arguments, companions through their static fields. */
public final class JavaProbe {
    private static final String SVG =
            "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 32 32\">"
                    + "<rect id=\"bg\" width=\"32\" height=\"32\" fill=\"#123456\"/>"
                    + "<circle id=\"dot\" cx=\"16\" cy=\"16\" r=\"6\"/>"
                    + "<blink/></svg>";
    private static final float SIZE = 32f;
    private static final float CENTER = 16f;
    private static final float RADIUS = 6f;

    private JavaProbe() {}

    public static void main(String[] args) throws InterruptedException {
        System.out.print(summary());
    }

    public static String summary() throws InterruptedException {
        StringBuilder out = new StringBuilder();

        ParseResult parsed = BuildersKt.runBlocking(
                EmptyCoroutineContext.INSTANCE,
                (scope, continuation) -> VektorParser.Default.parse(
                        SVG, false, UnknownPolicy.Drop, CssPolicy.Inline, List.of("en"), continuation));
        line(out, "parse.elements", countNodes(parsed.getDoc()));
        line(out, "parse.issues", parsed.getIssues().size());
        line(out, "parse.unsupported", UnsupportedFeaturesKt.unsupportedFeatures(parsed).size());

        Affine identity = Affine.Companion.identity();
        SvgRect bg = Build.INSTANCE.rect(0f, 0f, SIZE, SIZE, null, null, new Style(), identity, "bg");
        SvgCircle dot = Build.INSTANCE.circle(CENTER, CENTER, RADIUS, new Style(), Affine.Companion.translate(1f, 2f), "dot");
        ImmutableList<SvgNode> children = ExtensionsKt.<SvgNode>persistentListOf(bg, dot);
        SvgSvg root = Build.INSTANCE.svg(
                new Rect(0f, 0f, SIZE, SIZE), children, PreserveAspectRatio.Companion.getDEFAULT(), new Style(), identity, "root", null, null);
        SvgDocument built = Build.INSTANCE.document(root);
        line(out, "build.elements", countNodes(built));
        line(out, "build.dot", built.getElementById("dot") != null);

        AtomicInteger issues = new AtomicInteger();
        List<Renderable> tree = VektorPipeline.Default.renderTree(built, null, issue -> {
            issues.incrementAndGet();
            return Unit.INSTANCE;
        });
        line(out, "pipeline.roots", tree.size());
        line(out, "pipeline.issues", issues.get());
        Rect bounds = VektorPipeline.Default.intrinsicBounds(built);
        line(out, "pipeline.bounds", bounds.getX() + "," + bounds.getY() + "," + bounds.getWidth() + "," + bounds.getHeight());

        SvgWriteResult written = SvgWriterKt.writeSvg(built);
        line(out, "write.length", written.getSvg().length());
        line(out, "write.issues", written.getIssues().size());
        return out.toString();
    }

    private static int countNodes(SvgDocument doc) {
        AtomicInteger count = new AtomicInteger();
        doc.walk(node -> {
            count.incrementAndGet();
            return Unit.INSTANCE;
        });
        return count.get();
    }

    private static void line(StringBuilder out, String key, Object value) {
        out.append(key).append('=').append(value).append('\n');
    }
}
