Sample datasets bundled with Statistics Studio (load with "sysuse <name>")

auto        1978 Automobile Data (74 cars), the classic Stata example.
census      1980 Census Data by State.
nlsw_panel  SYNTHETIC nlswork-like panel: 400 women (idcode) x 5 waves (year = 70 73 77 82 88),
            2000 rows. Variables: idcode year age grade ln_wage tenure union south.
            Generated with a fixed seed from
              ln_wage = 0.4 + 0.07 grade + 0.03 age - 0.0004 age^2 + 0.035 tenure
                        + 0.12 union - 0.10 south + a_i + e_it,
              a_i ~ N(0, 0.25^2), e_it ~ N(0, 0.28^2).
            It is NOT the real NLS Young Women data; use it for practice only.
tsmacro     SYNTHETIC quarterly macro series, 1995q1-2024q4 (120 quarters).
            Variables: t (1..120) date (string "1995q1") year quarter gdp inflation unemp interest.
            gdp is a log random walk with drift, inflation AR(1), unemployment follows an
            Okun-type relation to growth, interest follows a Taylor-type rule. Not real data.
