package org.pqc.host;

import java.util.List;

import javax.smartcardio.Card;
import javax.smartcardio.CardChannel;
import javax.smartcardio.CardTerminal;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.TerminalFactory;

/** A PC/SC reader through javax.smartcardio. */
public final class PcscTransport implements Transport {
    private final Card card;
    private final CardChannel channel;

    /** Connects to the first reader whose name contains {@code readerHint}, or the first with a card. */
    public PcscTransport(String readerHint) throws Exception {
        List<CardTerminal> terminals = TerminalFactory.getDefault().terminals().list();
        CardTerminal chosen = null;
        for (CardTerminal t : terminals) {
            if (readerHint != null ? t.getName().toLowerCase().contains(readerHint.toLowerCase())
                    : t.isCardPresent()) {
                chosen = t;
                break;
            }
        }
        if (chosen == null) {
            throw new IllegalStateException(readerHint != null
                    ? "no reader matches \"" + readerHint + "\" among " + names(terminals)
                    : "no reader with a card among " + names(terminals));
        }
        card = chosen.connect("*");
        channel = card.getBasicChannel();
        System.err.println("Reader: " + chosen.getName());
    }

    private static String names(List<CardTerminal> terminals) {
        StringBuilder sb = new StringBuilder("[");
        for (CardTerminal t : terminals) {
            sb.append(sb.length() > 1 ? ", " : "").append(t.getName());
        }
        return sb.append(']').toString();
    }

    @Override
    public byte[] transmit(byte[] command) throws Exception {
        return channel.transmit(new CommandAPDU(command)).getBytes();
    }

    @Override
    public void close() throws Exception {
        card.disconnect(false);
    }
}
