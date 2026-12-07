INSERT INTO company_alias(startup_id, alias, normalized_alias)
SELECT s.id, aliases.alias, aliases.normalized_alias
FROM startup s
JOIN (VALUES
    ('razorpay', 'Razorpay Software Private Limited', 'razorpay software private limited'),
    ('zerodha', 'Zerodha Broking Limited', 'zerodha broking limited'),
    ('flipkart', 'Flipkart Internet Private Limited', 'flipkart internet private limited'),
    ('bajaj finance', 'Bajaj Finance Limited', 'bajaj finance limited'),
    ('federal bank', 'The Federal Bank Limited', 'the federal bank limited'),
    ('bny', 'BNY Mellon', 'bny mellon'),
    ('bny', 'The Bank of New York Mellon', 'the bank of new york mellon')
) AS aliases(company_name, alias, normalized_alias)
  ON aliases.company_name = s.normalized_name
ON CONFLICT DO NOTHING;
