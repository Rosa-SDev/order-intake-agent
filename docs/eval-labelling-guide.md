# Labelling guide for the second evaluation set

How each message of `src/test/resources/eval/messages-v2.json` gets its expected answer
([ADR-0010](adr/0010-evaluate-with-more-messages-repeated-runs-and-a-second-model.md)). The scoring
rules are those of [ADR-0004](adr/0004-evaluate-extraction-with-a-fixed-message-set.md); this guide
says how to write labels that those rules can score fairly.

The messages were written by a language model of another family than the evaluated ones, in three
styles, `C1` to `C3`. Each one was written for a situation of the list at the top of the file, and
`writerSituation` is the id of that situation.

## Who labels what, and when

1. **Every message is labelled** with this guide, and the labels are checked by a person, **before
   any model being evaluated has seen the set**. A label is never changed after a run, except to fix a
   typing mistake, which the commit then says.
2. **The intent is the one of the situation.** When the message, read with the rules below, could
   reasonably get another intent, or any of its labels is open to argument, it is marked
   `"ambiguous": true`. A message whose labelled intent is not the one of its situation must be
   marked. Ambiguous messages are reported apart and do not count in the main metric. A message that
   is merely hard is labelled like any other.
3. **The project's author labels a fifth of the set blind**, without seeing these labels: the
   messages whose `id` leaves 3 when divided by 5, chosen before reading them. Those labels go in
   `src/test/resources/eval/blind-labels-v2.csv`, one row per message with the columns `id`,
   `mensaje` and the eight fields; a row with an empty intent is not labelled yet. The two sets of
   labels are not reconciled: their agreement is a result, reported field by field.

## The general rule: absent is absent

A field gets a value only when the message states it. Anything the labeller would have to guess,
infer from habit or complete from context stays out of the label. A model that invents a value is
wrong, exactly as one that misses a stated value.

- No defaults: "unas" is no quantity; a message that names no flavor has no product, even if only
  one flavor is on sale.
- No knowledge of the customer: "lo de siempre" states nothing.
- Leave a field out rather than writing `null`. Both mean the same to the scoring.

## Fields

### `intent`

One of `AVAILABILITY`, `PRICE`, `PRODUCT_QUESTION`, `RESERVE`, `CHANGE`, `CANCEL`, `PICKUP`,
`PAYMENT_NOTICE`, `LOGISTICS`, `OTHER`; for a message that is not ambiguous, the one of its
situation.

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
`CHANGE` or `CANCEL`, then `PICKUP`, then `PAYMENT_NOTICE`, then any question. When this order gives
another intent than the situation's, the message is ambiguous.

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
  "author": "C2",
  "writerSituation": 5,
  "ambiguous": false,
  "message": "…",
  "expected": {"intent": "RESERVE", "quantity": 2, "fulfillment": "DELIVERY", "location": "bloque 33"}
}
```

`EvaluationSetV2Test` checks the file in every build: its shape, the styles, the situations, the
labels, and that no message is too similar to one of the first set or appears in the prompt.
