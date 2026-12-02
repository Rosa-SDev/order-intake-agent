# Labelling guide for the second evaluation set

How each message of `src/test/resources/eval/messages-v2.json` gets its expected answer
([ADR-0010](adr/0010-evaluate-with-messages-and-models-we-did-not-choose.md)). The scoring rules
are those of [ADR-0004](adr/0004-evaluate-extraction-with-a-fixed-message-set.md); this guide says
how to write labels that those rules can score fairly.

This guide is for the people who label. The people who write messages never see it, nor the
prompt, the code or the first set: they get only the brief.

## Who labels what, and when

1. **The writer** (`W1`, `W2`, …) writes the message and says which situation of the brief it is
   about. That situation is recorded as `writerSituation`, one of the intents below, and it is the
   expected intent.
2. **The labeller**, the project's author, fills in every other field of `expected` with this
   guide, **before any model has seen the set**. A label is never changed after a run, except to fix
   a typing mistake, which the commit then says.
3. If the labeller reads a different intent than the writer's situation, the message is marked
   `"ambiguous": true`, and `expected.intent` keeps the writer's situation. Ambiguous messages are
   reported apart and do not count in the main metric. Nothing else makes a message ambiguous: a
   message that is merely hard is labelled like any other.
4. **A second labeller** labels at least a fifth of the messages, chosen before reading them (every
   fifth `id`), without seeing the first labels. The second label goes in `secondLabel`. The two are
   not reconciled: their agreement is a result, reported field by field.

## The general rule: absent is absent

A field gets a value only when the message states it. Anything the labeller would have to guess,
infer from habit or complete from context stays out of the label. A model that invents a value is
wrong, exactly as one that misses a stated value.

- No defaults: "unas" is no quantity; a message that names no flavor has no product, even if only
  one flavor is on sale.
- No knowledge of the customer: "lo de siempre" states nothing.
- Leave a field out rather than writing `null`. Both mean the same to the scoring.

## Fields

### `intent` (from the writer)

One of `AVAILABILITY`, `PRICE`, `PRODUCT_QUESTION`, `RESERVE`, `CHANGE`, `CANCEL`, `PICKUP`,
`PAYMENT_NOTICE`, `LOGISTICS`, `OTHER`.

| Intent | The message… |
|---|---|
| `AVAILABILITY` | asks whether there are cookies |
| `PRICE` | asks what they cost |
| `PRODUCT_QUESTION` | asks about a flavor, or which flavors there are |
| `RESERVE` | asks to hold, set aside, sell or bring cookies, whatever the quantity |
| `CHANGE` | moves or modifies something already reserved |
| `CANCEL` | gives up something already reserved, without asking for another day or quantity |
| `PICKUP` | is coming for cookies already reserved, even if it also asks where the seller is |
| `PAYMENT_NOTICE` | says a payment was made, without asking for cookies |
| `LOGISTICS` | asks where or when the seller can be found, without collecting a reservation |
| `OTHER` | anything else |

A message that does several things takes the one that commits the customer most: `RESERVE`, then
`CHANGE` or `CANCEL`, then `PICKUP`, then `PAYMENT_NOTICE`, then any question. When the labeller
applies this order and gets another intent than the writer's situation, the message is ambiguous.

### `product`

The flavor exactly as the catalog at the top of the file writes it, when the message names one
flavor that is recognisably that one ("la de vainilla" is "Vainilla con chips"). A flavor that is
not in the catalog is written as the customer wrote it ("la de fresa" is `fresa`), so that a model
replacing it with a catalog flavor is wrong. Several flavors in one message: no
product and no quantity.

### `quantity`

A whole number, only when the message states how many cookies it asks for.

- "una", "un", "1" as an amount asked for: `1`. "una docena": `12`.
- "unas", "varias", "las de siempre", "la mía": no quantity.
- A quantity for several flavors together ("dos de vainilla y una de chocolate"): no quantity.

### `fulfillment`

`DELIVERY` when the customer asks to be brought the cookies ("llévame", "me la traes"), `PICKUP`
when they will come for them ("paso por", "voy por la mía"). Saying where they are is not asking
for a delivery.

### `location` and `timeWindow`: free text

Both are scored by checking that the expected words appear in the answer, ignoring case, accents
and punctuation; extra words in the answer are accepted. So the label is **the shortest words that
any right answer must contain**, taken from the message:

- "estoy en el bloque 33 hasta las 11" → `location: "bloque 33"`, `timeWindow: "11"`.
- "mañana después del almuerzo" → `timeWindow: "mañana"`; "después del almuerzo" is optional
  context, not required words.
- A time without a place, or a place without a time: label only the one that is there.
- Never translate or normalize: "el jueves" stays `jueves`, not a date.

### `paymentMethod`

`TRANSFER` for bank transfers and payment keys ("te transfiero", "por Nequi", "llave"), `CASH` for
cash ("en efectivo", "te pago en billetes"). A promise to pay that names no method has none.

### `creditRequested`

`true` only when the customer asks to pay later than they receive the cookies ("te pago el lunes",
"fíame"). Paying today or on receiving the cookies is not credit. Leave it out when false.

## Writing the entry

```json
{
  "id": 41,
  "author": "W2",
  "writerSituation": "RESERVE",
  "message": "…",
  "expected": {"intent": "RESERVE", "quantity": 2, "fulfillment": "DELIVERY", "location": "bloque 33"},
  "ambiguous": false,
  "secondLabel": {"intent": "RESERVE", "quantity": 2, "fulfillment": "DELIVERY", "location": "bloque 33"}
}
```

`secondLabel` appears only on the messages the second labeller took. `EvaluationSetV2Test` checks
the file in every build: shape, writers, labels, the share of second labels, and that no message
repeats one of the first set or appears in the prompt.
