package am.mghon._43.questionnaire;

import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.WebUtils;

import java.io.IOException;
import java.util.UUID;

@Component
class QuestionnaireResultsFilter implements Filter {
    static final String ATTRIBUTE = QuestionnaireResultsFilter.class.getName();
    private final RenderTransaction renderTransaction;

    QuestionnaireResultsFilter(RenderTransaction renderTransaction) {
        this.renderTransaction = renderTransaction;
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        var session = ((HttpServletRequest) request).getSession();
        // Steps take the session mutex before accessing the database. Results use the same order.
        synchronized (WebUtils.getSessionMutex(session)) {
            var httpResponse = (HttpServletResponse) response;
            renderTransaction.render(request, httpResponse, chain);
            if (httpResponse.getStatus() == HttpServletResponse.SC_OK
                    && request.getAttribute(ATTRIBUTE) instanceof Displayed
                    && session.getAttribute(QuestionnaireSession.ATTRIBUTE) instanceof QuestionnaireSession state) {
                state.displayed = state.shortlist;
            }
        }
    }

    @Component
    static class RenderTransaction {
        private final QuestionnaireService service;

        RenderTransaction(QuestionnaireService service) {
            this.service = service;
        }

        // Keep the journey row locked until MVC finishes rendering and completion is recorded.
        @Transactional(rollbackFor = Exception.class)
        void render(ServletRequest request, HttpServletResponse response, FilterChain chain)
                throws IOException, ServletException {
            chain.doFilter(request, response);
            if (response.getStatus() == HttpServletResponse.SC_OK
                    && request.getAttribute(ATTRIBUTE) instanceof Displayed displayed) {
                service.recordCompletion(displayed.id(), displayed.zeroMatch());
            }
        }
    }

    record Displayed(UUID id, boolean zeroMatch) {
    }
}
