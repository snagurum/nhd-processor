
ALTER TABLE re.ticker_list ADD COLUMN IF NOT EXISTS inclusions text;
ALTER TABLE re.ticker_list ADD COLUMN IF NOT EXISTS exclusions text;
delete from re.ticker_list;
insert into re.ticker_list(name,active_From, ticker_list)values('ALL','2024/01/01', '***ALL***') ON CONFLICT (name,active_from) DO NOTHING;

