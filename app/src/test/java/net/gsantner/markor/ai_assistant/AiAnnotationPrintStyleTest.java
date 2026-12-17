package net.gsantner.markor.ai_assistant;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.Test;

public class AiAnnotationPrintStyleTest {
    @Test
    public void printCssNeutralizesFitToWidthWrappersAndHidesEmptyAnnotationLayer() {
        final String script = AiAnnotationWebBridge.getInjectorScript();

        assertThat(script).contains(
                "@media print{",
                "html body #markor-annot-spacer,html body #markor-annot-page",
                "transform:none!important",
                "-webkit-transform:none!important",
                "width:auto!important;max-width:100%!important;height:auto!important",
                "min-height:0!important;overflow:visible!important;position:static!important",
                "html body.markor-annot-print-empty #markor-annot-spacer",
                "html body.markor-annot-print-empty #markor-annot-page",
                "display:contents!important",
                "html body.markor-annot-print-empty #markor-annot-layer{display:none!important;}",
                "html body.markor-annot-print-ink #markor-annot-page{position:relative!important;width:100%!important;",
                "html body.markor-annot-print-ink #markor-annot-layer{display:block!important;width:100%!important;",
                "height:auto!important;filter:none!important;");
    }

    @Test
    public void printCssHidesAnnotationAndFloatingUiAndPausesReprojection() {
        final String script = AiAnnotationWebBridge.getInjectorScript();

        assertThat(script).contains(
                "html body #markor-annot-toolbar",
                "html body #markor-annot-layer .annot-hover",
                "html body #markor-annot-layer canvas",
                "html body canvas.markor-annot-canvas",
                "html body #markor-annot-canvas",
                "html body [data-markor-annotation-ui]",
                "html body .markor-ai-floating-button",
                "html body [data-markor-floating-ai]",
                "html body .markor-tikz-loading{display:none!important;}",
                "const visible=state.showInk&&state.printInk&&state.items.length>0;",
                "function isPrinting(){return state.printing||(window.matchMedia&&window.matchMedia('print').matches);}",
                "function scheduleReprojection(){if(isPrinting()||state.measureFrame)return;",
                "function updatePageScale(){if(isPrinting())return;",
                "function reprojectAllAnnotations(){if(isPrinting())return;",
                "if(!isPrinting())reprojectAllAnnotations();",
                "html.markor-writing-layout{font-size:var(--markor-print-font-size,100%)!important;}");
    }
}
