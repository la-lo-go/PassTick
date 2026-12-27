package org.ligi.passandroid.imports

import org.ligi.passandroid.model.pass.PassType

/** The words of tickets and cards in English, Spanish, Catalan, French, German, Italian, and Portuguese. */
internal object DocumentWords {

    /** One of these words is enough to know the type. */
    val STRONG_TYPE_WORDS: Map<PassType, Regex> = mapOf(
        PassType.BOARDING to words(
            "boarding pass|tarjeta de embarque|targeta d'embarcament|carte d'embarquement|bordkarte|carta d'imbarco|cartão de embarque|" +
                "billete de (?:tren|autobús|avión)|train ticket|bus ticket|fahrkarte|biglietto ferroviario|e-ticket receipt",
        ),
        PassType.COUPON to words(
            "cupón|cupon|cupó|coupon|cupom|vale de descuento|promo code|discount code|\\d+ ?% off|money-off",
        ),
        PassType.VOUCHER to words(
            "gift ?card|gift voucher|tarjeta regalo|targeta regal|geschenkkarte|geschenkgutschein|carte cadeau|chèque-cadeau|carta regalo|" +
                "buono regalo|cartão presente|gift code|cheque regalo",
        ),
        PassType.LOYALTY to words(
            "membership|member card|loyalty|tarjeta de (?:socio|fidelización|cliente|puntos)|tarjeta cliente|carné de|carnet de|" +
                "library card|kundenkarte|mitgliedskarte|carte de (?:fidélité|membre)|carta fedeltà|tessera|cartão de (?:sócio|fidelidade)|" +
                "nº (?:de )?socio|member since|socio desde|miembro desde",
        ),
        PassType.EVENT to words(
            "concierto|concert|konzert|concerto|festival|teatro|teatre|theatre|theater|théâtre|cine|cines|cinema|museo|museu|museum|musée|" +
                "admit one|eintrittskarte|billet d'entrée|dorsal",
        ),
    )

    val TYPE_WORDS: Map<PassType, Regex> = linkedMapOf(
        PassType.BOARDING to words(
            "boarding|embarque|embarquement|airways|airlines|imbarco|flight|vuelo|vol|flug|volo|voo|gate|billete|tren|train|bahn|ice|tgv|ave|" +
                "bahnhof|hbf|gare|treno|trem|comboio|carrozza|voiture|wagen|coche|vagón|andén|platform|binario|voie|estación|gleis|autobús|" +
                "autobuses|bus|coach|flixbus|renfe|ferry|asiento|departs|arrives|departure|arrival|salida|llegada|abfahrt|ankunft|" +
                "partenza|arrivo|départ|arrivée|origen|destino|origin|destination",
        ),
        PassType.COUPON to words(
            "gutschein|voucher code|descuento|discount|rabatt|réduction|sconto|desconto|-\\d+ ?%|\\d+ ?€ de descuento|oferta|offer|" +
                "promoción|código|use by|redeem|canjear|canjea|no acumulable|compra mínima|minimum spend|próxima compra|free",
        ),
        PassType.VOUCHER to words("saldo|balance|claim code|pin|importe|valor|card number|guthaben"),
        PassType.LOYALTY to words(
            "socio|socia|member|mitglied|adhérent|puntos|points|punti|punkte|club card|club|fidelidad|fidelización|tarjeta|family|lector|" +
                "customer number|kundennummer|rewards",
        ),
        PassType.EVENT to words(
            "entrada|entradas|entry|gira|tour|live|salle|ópera|opera|opéra|oper|película|sesión|séance|butaca|butacas|fila|row|platea|" +
                "sector|grada|stand|block|estadio|stadium|stadion|stadio|arena|partido|match|puertas|doors|einlass|apertura|show|admission|" +
                "visita|visit|conference|admit|sala|abono|reihe|parkett|stehplatz|pista general|general admission|audioguía|audioguide|" +
                "adulto|adult|exposición|exhibition|maratón|marathon|carrera|carreras|race|inscripción|" +
                "orquesta|orchestra|concurso|meetup|congreso|congress|workshop|taller|seminar|feria|expo|convention|pase",
        ),
        PassType.GENERIC to words(
            "factura|invoice|rechnung|facture|fattura|parking|aparcamiento|parkplatz|reserva|reservation|reservierung|réservation|" +
                "prenotazione|booking confirmation|check-in|check-out|hotel|noches|nights|nächte|pista|cita|appointment|termin|" +
                "consulta|hospital|clínica|clinic|doctor|restaurante|restaurant|mesa|personas",
        ),
    )

    // A date or time after one of these words is not the moment when the pass is used.
    val UNRELATED = words(
        "compra|comprado|comprada|comprat|emitido|emitida|emisión|expedido|expedida|emesso|emessa|issued|issue date|émis|ausgestellt|" +
            "pedido|ordered|order date|order|gebucht|gekauft|bestellt|booked|booked on|acheté|réservé le|acquistato|venta|cargo|factura|" +
            "periodo|período|socio desde|miembro desde|cliente desde|since|seit|depuis|purchased|" +
            "purchase date|check-in realizado|nacimiento|birth|geburtsdatum|return|vuelta|regreso|check-out|cierra|vencimiento|printed|impreso",
    )
    val DEADLINE = words(
        "puertas|doors|gates|einlass|límite|limite|closes|close|embarque|boarding|imbarco|embarquement|llegada|arrives|arrival|arrivo|" +
            "arrivée|ankunft|hasta|until|bis|presentación|an",
    )
    val START = words(
        "salida|departs|departure|départ|partenza|abfahrt|ab|inicio|start|starts|show|hora|entry|sesión|comienzo|ore|beginn|début|inizio|flight departs",
    )
    val VENUE = words(
        "teatro|teatre|theatre|theater|théâtre|comédie|sala|salle|estadio|estadi|stadium|stadion|stadio|auditorio|auditori|auditorium|" +
            "arena|museo|museu|museum|musée|palacio|palau|palais|palazzo|pabellón|cinesa|cines|cinema|centro|center|centre|campus|hotel|" +
            "hostal|alhambra|parc|park|parque|recinto|hall|halle|kursaal|opera house|staatsoper|philharmonie|basílica|basilica|catedral|" +
            "cathedral|castillo|castle|monasterio|zoo|aquarium|acuario|jardín|gardens|ciudad de las artes|velódromo|circuito|plaza de toros|" +
            "funkhaus|scala|opéra|feria|fira|galería|gallery|hospital|clínica|clinic|centro de salud",
    )
    val STREET = Regex("(?i)^(c/|calle|avda|avenida|plaza|paseo|rue|via |la rambla)|\\d+(st|nd|rd|th) street|\\b\\d{5}\\b")

    /** Companies that sell tickets for others. Their name is never the title. */
    val SELLERS = words(
        "ticketmaster|eventim|axs|dice|telecharge|eventbrite|entradas\\.com|entradas|thefork|booking\\.com|playtomic|fever|" +
            "see tickets|stubhub|ticketek|fnac spectacles|wegow|atrápalo|tickets\\.com|trainline|omio|laliga|nfl|nba|uefa",
    )

    /** Words that name a kind of document or a field, not the pass. */
    val DESCRIPTION = words(
        "ticket|tickets|entrada|entrance|admission|billete|billet|billette|biglietto|bilhete|fahrkarte|boarding pass|tarjeta|targeta|" +
            "card|karte|carte|cartão|carné|carnet|coupon|cupón|cupó|voucher|gutschein|factura|invoice|receipt|reserva|reservation|" +
            "reservierung|réservation|booking|confirmación|confirmation|confirmed|confirmada|cita|presenta|scan|válido|válida|valid|" +
            "gültig|valable|localizador|nº|no\\.|order|pedido|precio|price|asiento|seat|fila|row|butaca|sector|puerta|gate|adulto|adult|" +
            "titular|pasajero|passenger|member|membership|socio|código|code|pin|importe|total|puertas|doors|inicio|apertura|general|" +
            "tu viaje|acceso|access|salida|llegada|origen|destino|fecha|date|hora|time|plaza|coche|tarifa|vose|imax",
    )

    /** Words of a transport ticket that are not part of the name of a place. */
    val NOT_A_PLACE = words(
        "ticket|tickets|billete|billet|biglietto|bilhete|fahrkarte|sparpreis|boarding|embarque|tarjeta|reserva|reservierung|" +
            "localizador|booking|asiento|seat|sitzplatz|posto|coche|coach|wagen|voiture|carrozza|fila|row|gleis|binario|andén|platform|" +
            "voie|gate|grupo|group|zone|equipaje|bag|fecha|datum|date|data|zeit|hora|time|ore|halt|tarifa|precio|price|clase|class|" +
            "klasse|classe|pasajero|pasajeros|passenger|vuelo|flight|flug|tren|train|zug|treno|queue|priority|adulto|adult|" +
            "$ORIGIN_LABELS|$DESTINATION_LABELS",
    )

    /** Names of a field that holds the start or the end of a trip. */
    const val ORIGIN_LABELS = "origen|origin|from|von|desde|départ|partenza|departure|departs|salida|abfahrt|ab"
    const val DESTINATION_LABELS = "destino|destination|to|nach|arrivée|arrivo|arrival|arrives|llegada|ankunft|an"

    fun words(alternatives: String) =
        Regex("(?<![\\p{L}\\d])(?:$alternatives)(?![\\p{L}\\d])", RegexOption.IGNORE_CASE)
}
