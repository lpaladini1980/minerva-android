package it.paladia.minerva.core;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

/** What went wrong, in plain Italian: the app never shows an exception's own text (it may be English or hold data). */
public final class Messages {
    private Messages() {
    }

    public static String reason(Throwable e) {
        if (e instanceof UnknownHostException || e instanceof ConnectException || e instanceof NoRouteToHostException
                || e instanceof SocketTimeoutException) {
            return "Non riesco a raggiungere DidUp: controlla la connessione.";
        }
        String m = e == null || e.getMessage() == null ? "" : e.getMessage();
        if (m.startsWith("SSO login failed")) return "DidUp non accetta utente o password.";
        if (m.contains("HTTP 5")) return "DidUp non risponde in questo momento.";
        if (m.contains(" non riuscita")) return "DidUp ha rifiutato la richiesta.";
        if (m.startsWith("Allegato")) return "Non riesco a scaricare l'allegato da DidUp.";
        return "DidUp ha risposto in un modo che Minerva non conosce. Riprova più tardi.";
    }
}
