package docvault.service.log;

/** One more field of a log line. The names are fixed, and no type takes a free text. */
public sealed interface Field
        permits IdField,
                CodeField,
                NumberField,
                TimeField,
                CommitField,
                SqlField,
                ProviderField,
                PackField,
                RecordField,
                HashField {

    /** The name in the log. */
    String key();

    /** A text or a number. */
    Object value();
}
