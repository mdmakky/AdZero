# Test case specification

Generated from the source by `documentation/tools/test_cases.py`. Each test name states the expected behaviour.

## Unit: `:core:data`

| ID | Class | Expected behaviour |
|---|---|---|
| TC-001 | AdActivityTest | clear forgets open sessions so none comes back with old counts |
| TC-002 | AdActivityTest | lookups queued before clear are dropped |
| TC-003 | AdActivityTest | a batch waits2s and reads the uid then |
| TC-004 | AdActivityTest | a session is inserted then updated by key and anew one after it closes |
| TC-005 | AdActivityTest | an update after clear inserts again |
| TC-006 | AdActivityTest | log activity off classifies and writes nothing |
| TC-007 | AdActivityTest | monitor off stores nothing for that package only |
| TC-008 | AdActivityTest | retention keeps30 days and at most5000 sessions |
| TC-009 | AllowanceRepositoryTest | an allowance ends on time and its row is deleted |
| TC-010 | AllowanceRepositoryTest | allow again extends and revoke ends |
| TC-011 | AllowanceRepositoryTest | rows that ended while stopped are deleted on start |
| TC-012 | AllowanceRepositoryTest | the uid follows areinstall |
| TC-013 | BackupCodecTest | writes exactly the backup sections |
| TC-014 | BackupCodecTest | never writes excluded data |
| TC-015 | BackupCodecTest | round trip |
| TC-016 | BackupCodecTest | rejects aresolver this app cannot use |
| TC-017 | BackupCodecTest | corpus base is valid |
| TC-018 | BackupCodecTest | rejects every malformed file |
| TC-019 | BackupCodecTest | newer format has its own message |
| TC-020 | BackupCodecTest | rejects afile over one megabyte |
| TC-021 | BackupCodecTest | rejects too many rules |
| TC-022 | BackupCodecTest | lists every problem not only the first |
| TC-023 | BackupCryptoTest | round trips and is recognised |
| TC-024 | BackupCryptoTest | two encryptions differ |
| TC-025 | BackupCryptoTest | wrong password and changed file are refused |
| TC-026 | BackupCryptoTest | refuses what it cannot open |
| TC-027 | FirewallRepositoryTest | package rule becomes uid mask |
| TC-028 | FirewallRepositoryTest | shared uid takes union and flags conflict |
| TC-029 | FirewallRepositoryTest | shared uid with one ruled package conflicts |
| TC-030 | FirewallRepositoryTest | groups are sorted by label |
| TC-031 | FirewallRepositoryTest | reinstall with new uid moves rule |
| TC-032 | FirewallRepositoryTest | reused uid gets unruled default |
| TC-033 | FirewallRepositoryTest | unknown uid follows setting |
| TC-034 | FirewallRepositoryTest | firewall off is open |
| TC-035 | FirewallRepositoryTest | set rule writes every package of the group and clear rule removes it |
| TC-036 | FirewallRepositoryTest | mask zero is an explicit allow that beats ablocking default |
| TC-037 | FirewallRepositoryTest | orphan rules are kept and listed |
| TC-038 | FirewallRepositoryTest | missing active profile falls back to profile1 |
| TC-039 | FirewallRepositoryTest | switching profile emits exactly one new policy |
| TC-040 | FirewallRepositoryTest | policy is open until firewall enabled |
| TC-041 | FirewallRepositoryTest | set unruled default writes active profile |
| TC-042 | FirewallRepositoryTest | profile scoped edits leave the active profile and its policy alone |
| TC-043 | FirewallRepositoryTest | installed apps refresh replaces the list |
| TC-044 | FlowLogTest | record never blocks and keeps the newest |
| TC-045 | FlowLogTest | writes with the event log bounds |
| TC-046 | FlowLogTest | log activity off writes nothing |
| TC-047 | FlowLogTest | last active is amap |
| TC-048 | PrivacyStatsTest | a batch is summed per day domain app and verdict |
| TC-049 | PrivacyStatsTest | day boundary is local midnight |
| TC-050 | PrivacyStatsTest | activity off writes nothing |
| TC-051 | PrivacyStatsTest | a burst never blocks and stays within the row budget |
| TC-052 | RewardAppSettingsTest | no row means defaults and each setter keeps the other field |
| TC-053 | SettingsRepositoryTest | defaults then stores changes |
| TC-054 | SettingsRepositoryTest | unknown stored theme falls back to system |
| TC-055 | SettingsRepositoryTest | firewall defaults then round trip |
| TC-056 | SettingsRepositoryTest | kill switch is off by default then round trips |
| TC-057 | SettingsRepositoryTest | live speed is off by default then round trips |
| TC-058 | SettingsRepositoryTest | banking is off by default then round trips |
| TC-059 | TemplateRulesTest | each template blocks its kinds |
| TC-060 | TemplateRulesTest | rules cover the whole shared uid group on both networks |
| TC-061 | UsageTest | apps are ranked with splits and days are continuous |
| TC-062 | UsageTest | no split means unknown foreground |

## Unit: `:core:design`

| ID | Class | Expected behaviour |
|---|---|---|
| TC-063 | ContrastTest | dark meets wcag aa |
| TC-064 | ContrastTest | light meets wcag aa |
| TC-065 | ContrastTest | dark extras meet wcag aa |
| TC-066 | ContrastTest | light extras meet wcag aa |

## Unit: `:engine`

| ID | Class | Expected behaviour |
|---|---|---|
| TC-067 | AdClassifierTest | one row per rule |
| TC-068 | AdClassifierTest | ignores failed and non ad lookups |
| TC-069 | AdClassifierTest | counts per domain and outcome |
| TC-070 | AdClassifierTest | gap of exactly thirty seconds keeps the session |
| TC-071 | AdClassifierTest | mixed families in one session |
| TC-072 | AdClassifierTest | allowed after blocked is medium |
| TC-073 | AdClassifierTest | sessions are per uid |
| TC-074 | AdClassifierTest | cap closes the oldest session |
| TC-075 | AdClassifierTest | batch stays fast |
| TC-076 | AdClassifierTest | trace corpus |
| TC-077 | AdNetworksTest | matches on label boundaries |
| TC-078 | AdNetworksTest | ignores case and trailing dot |
| TC-079 | AdNetworksTest | most specific host gives the role |
| TC-080 | AdNetworksTest | eleven families each with asource |
| TC-081 | AdNetworksTest | duplicate hosts are rejected |
| TC-082 | AdNetworksTest | lab family is separate until added |
| TC-083 | AutomationTest | precedence is fixed and disabled rules never match |
| TC-084 | AutomationTest | metered rules are shadowed only when both network rules exist |
| TC-085 | DnsEngineTest | allowed query is forwarded with client id |
| TC-086 | DnsEngineTest | blocked query never reaches upstream |
| TC-087 | DnsEngineTest | cache ages ttl then expires |
| TC-088 | DnsEngineTest | new block rule applies to cached names |
| TC-089 | DnsEngineTest | cloaked tracker is blocked unless user allows the name |
| TC-090 | DnsEngineTest | events carry category and uid |
| TC-091 | DnsEngineTest | self test names are answered locally and never sent upstream |
| TC-092 | DnsEngineTest | failure is servfail and not cached |
| TC-093 | DnsEngineTest | odd messages |
| TC-094 | DnsEngineTest | in flight queries are capped |
| TC-095 | DnsEngineTest | allowance lifts only ads and general list blocks |
| TC-096 | DnsEngineTest | allowance never lifts an alias of atracker or malware |
| TC-097 | DnsEngineTest | all apps lifts for any asker |
| TC-098 | DnsEngineTest | per uid allowance lifts only that uid |
| TC-099 | DnsEngineTest | allowance ends by the clock |
| TC-100 | DnsEngineTest | empty allowances take the old path |
| TC-101 | DnsTest | parses query with edns |
| TC-102 | DnsTest | blocked answers are unroutable |
| TC-103 | DnsTest | reads cnames and lowest ttl |
| TC-104 | DnsTest | negative ttl follows rfc2308 |
| TC-105 | DnsTest | follows compression pointers |
| TC-106 | DnsTest | rejects pointer loop |
| TC-107 | DnsTest | survives truncation and corruption |
| TC-108 | DohUpstreamTest | posts dns message over supplied socket |
| TC-109 | DohUpstreamTest | timeout recovers on retry |
| TC-110 | DohUpstreamTest | gives up after two timeouts |
| TC-111 | DohUpstreamTest | reconnects after network reset |
| TC-112 | DohUpstreamTest | rejects http errors oversized replies and wrong host |
| TC-113 | DomainHintsTest | reply addresses feed hints for the same app only |
| TC-114 | DomainHintsTest | blocked or unattributed lookups add nothing and size is bounded |
| TC-115 | DomainsTest | label check matches the old regex |
| TC-116 | FilterTest | set covers subdomains only |
| TC-117 | FilterTest | only ads and general list blocks are liftable |
| TC-118 | FilterTest | user rules beat lists and specific beats general |
| TC-119 | FilterTest | profile rules beat global rules which beat lists |
| TC-120 | FilterTest | most specific category labels aname in several lists |
| TC-121 | FilterTest | decide stays within budget |
| TC-122 | FilterTest | parses hosts lines |
| TC-123 | FilterTest | normalizes user input |
| TC-124 | FirewallPolicyTest | full block on any network |
| TC-125 | FirewallPolicyTest | mobile rule |
| TC-126 | FirewallPolicyTest | roaming rule |
| TC-127 | FirewallPolicyTest | screen off rule |
| TC-128 | FirewallPolicyTest | network reason wins over screen off |
| TC-129 | FirewallPolicyTest | unruled default |
| TC-130 | FirewallPolicyTest | unknown uid |
| TC-131 | FirewallPolicyTest | system uids never blocked |
| TC-132 | FirewallPolicyTest | secondary user uses its own entry and system range by app id |
| TC-133 | FirewallPolicyTest | other follows wifi and none allows |
| TC-134 | FirewallPolicyTest | unknown network blocks apps blocked on any network |
| TC-135 | FirewallPolicyTest | open allows everything |
| TC-136 | FirewallPolicyTest | blocked uids filters by decide |
| TC-137 | FirewallPolicyTest | decide does not allocate per call |
| TC-138 | ListFetchTest | not modified sends both validators |
| TC-139 | ListFetchTest | ok with validators returns file hash and validators |
| TC-140 | ListFetchTest | ok without validators sends none and returns nulls |
| TC-141 | ListFetchTest | client and server errors throw and keep nothing |
| TC-142 | ListFetchTest | timeout throws |
| TC-143 | ListFetchTest | oversize is rejected by length and by stream |
| TC-144 | ListFetchTest | truncated body throws |
| TC-145 | ListFetchTest | copy hashes and caps |
| TC-146 | PrivacyScoreTest | weights are pinned |
| TC-147 | PrivacyScoreTest | passed earns weight and failed earns nothing |
| TC-148 | PrivacyScoreTest | any check that could not run hides the number |
| TC-149 | PrivacyScoreTest | checks that do not apply leave the total |
| TC-150 | ResolverTest | codec round trips presets and custom |
| TC-151 | ResolverTest | parse rejects what would not be encrypted or is malformed |
| TC-152 | ResolverTest | dot frames queries and reuses the connection |
| TC-153 | ResolverTest | fallback takes over then primary is retried after cooldown |
| TC-154 | ResolverTest | both down fails the lookup and no fallback means primary only |
| TC-155 | RuleCheckTest | notes each kind of rule |
| TC-156 | RuleCheckTest | adblock basic rules are read |
| TC-157 | ScheduleTest | table |
| TC-158 | ScheduleTest | every boundary of aweek leads to the next |
| TC-159 | TunnelProcessorTest | udp allowed and blocked |
| TC-160 | TunnelProcessorTest | oversized udp is truncated |
| TC-161 | TunnelProcessorTest | other ports are refused |
| TC-162 | TunnelProcessorTest | tcp query split across segments then close |
| TC-163 | TunnelProcessorTest | tcp large reply respects window and recovers loss |
| TC-164 | TunnelProcessorTest | tcp idle and unknown connections |
| TC-165 | TunnelProcessorTest | ignores junk packets |

## Unit: `:feature:firewall`

| ID | Class | Expected behaviour |
|---|---|---|
| TC-166 | FirewallLogicTest | summary names the resolved effect |
| TC-167 | FirewallLogicTest | system uids are not blockable |
| TC-168 | FirewallLogicTest | filters search and sort |

## Unit: `:feature:network`

| ID | Class | Expected behaviour |
|---|---|---|
| TC-169 | NetworkLogicTest | filters combine |
| TC-170 | NetworkLogicTest | unsupported never lowers the overall result |
| TC-171 | NetworkLogicTest | blocked lookups by category |

## Unit: `:feature:reward`

| ID | Class | Expected behaviour |
|---|---|---|
| TC-172 | CopyRulesTest | no string uses abanned word |
| TC-173 | CopyRulesTest | allow sheet says the app grants its own reward |

## Unit: `:firewall`

| ID | Class | Expected behaviour |
|---|---|---|
| TC-174 | ConnectionsTest | bytes update open flows and close moves them to history |
| TC-175 | ConnectionsTest | history is bounded |
| TC-176 | DecisionsTest | allowed flow is protected |
| TC-177 | DecisionsTest | blocked app is refused and never protected |
| TC-178 | DecisionsTest | resolver may only reach the virtual dns |
| TC-179 | DecisionsTest | unknown follows the setting |
| TC-180 | DecisionsTest | lookup failure counts as unknown |
| TC-181 | DecisionsTest | protect failure refuses |
| TC-182 | DecisionsTest | answers in order and submit never waits for the lookup |
| TC-183 | DnsGateTest | blocked app gets refused with its query id |
| TC-184 | DnsGateTest | blocked app tcp syn gets rst |
| TC-185 | DnsGateTest | allowed app is filtered by m1 |
| TC-186 | DnsGateTest | aaaa is answered empty without ipv6 underneath |
| TC-187 | DnsGateTest | aaaa goes to the filter with ipv6 underneath |
| TC-188 | DnsGateTest | garbage is ignored without areply |
| TC-189 | OpenFlowsTest | tracks distinct uids of open flows |
| TC-190 | OpenFlowsTest | closing an unknown flow is harmless |
| TC-191 | UnderlyingNetworkTest | ipv6 needs adefault route and aglobal address |
| TC-192 | UnderlyingNetworkTest | kind follows the transport |

## Unit: `:vpn`

| ID | Class | Expected behaviour |
|---|---|---|
| TC-193 | AdNoticesTest | allowances are per app in the full tunnel and for every app otherwise |
| TC-194 | AdNoticesTest | notice only for opted in high confidence failures at most every ten minutes |
| TC-195 | DiagnosticChecksTest | self test |
| TC-196 | DiagnosticChecksTest | upstream |
| TC-197 | DiagnosticChecksTest | private dns |
| TC-198 | DiagnosticChecksTest | always on and lockdown |
| TC-199 | DiagnosticChecksTest | ipv6 |
| TC-200 | DiagnosticChecksTest | list age |
| TC-201 | DiagnosticChecksTest | tracker list |
| TC-202 | DiagnosticChecksTest | own dns apps |
| TC-203 | DiagnosticChecksTest | probe query parses |
| TC-204 | NetChecksTest | unsupported is never failed |
| TC-205 | NetChecksTest | decisions |
| TC-206 | ProtectionHealthTest | protected only when every essential part is ok |
| TC-207 | ProtectionHealthTest | fallback in use is awarning and unsupported firewall is not agap |
| TC-208 | RetryPolicyTest | waits grow to aminute and stay there |
| TC-209 | RetryPolicyTest | gives up at the sixth failure only when nothing is blocked |
| TC-210 | RetryPolicyTest | a stable tunnel or areset starts the count again |
| TC-211 | RetryPolicyTest | early tries are five seconds apart |
| TC-212 | SpeedMeterTest | divides by the real time and adds networks |
| TC-213 | SpeedMeterTest | the status bar number stays short |
| TC-214 | SpeedMeterTest | a new or restarted interface is not ajump |
| TC-215 | TunnelHandoverTest | the replacement is open before the old tunnel stops, and the old one closes after it stopped |
| TC-216 | TunnelHandoverTest | the first tunnel being refused ends the run |
| TC-217 | TunnelHandoverTest | the first tunnel failing is thrown to the recovery loop |
| TC-218 | TunnelHandoverTest | a refused replacement leaves the old tunnel serving and is not retried |
| TC-219 | TunnelHandoverTest | an exception from establish leaves the old tunnel serving until a later try works |
| TC-220 | TunnelHandoverTest | failing to load a replacement leaves the old tunnel serving, and tries are limited |
| TC-221 | TunnelHandoverTest | going back to the running mode drops the replacement |
| TC-222 | TunnelHandoverTest | a slow stale replacement never replaces a newer one |
| TC-223 | TunnelHandoverTest | a mode that changes while the replacement opens is handed over again |
| TC-224 | TunnelHandoverTest | a request withdrawn and made again while it loads is not lost |
| TC-225 | TunnelHandoverTest | repeated handovers leave exactly one tunnel |
| TC-226 | TunnelHandoverTest | a tunnel that breaks without a replacement is thrown to the recovery loop |
| TC-227 | TunnelHandoverTest | a broken tunnel is reported before it closes, so another interface can take over |
| TC-228 | TunnelHandoverTest | being stopped is not a break |
| TC-229 | TunnelHandoverTest | the old tunnel breaking because it was replaced is not a failure |
| TC-230 | TunnelHandoverTest | turning protection off at the moment the replacement opens closes both |
| TC-231 | TunnelHandoverTest | turning protection off while a replacement loads closes everything and opens nothing |
| TC-232 | TunnelHandoverTest | a pause during a handover closes both, and the resumed tunnel has the newest mode |
| TC-233 | TunnelHandoverTest | concurrent requests and cancellation never leak a tunnel or serve two |
| TC-234 | BankingPolicyTest | first decision pauses when abanking app is already open |
| TC-235 | BankingPolicyTest | other apps never pause |
| TC-236 | BankingPolicyTest | leaving resumes exactly when the grace ends |
| TC-237 | BankingPolicyTest | coming back inside the grace stays paused and starts it afresh |
| TC-238 | BankingPolicyTest | switching between banking apps never resumes in between |
| TC-239 | BankingPolicyTest | never pauses while off without access or under lockdown |
| TC-240 | BankingPolicyTest | turning off losing access or lockdown resumes at once |
| TC-241 | BankingPolicyTest | removing the app resumes at once |
| TC-242 | BankingPolicyTest | screen off counts as leaving |
| TC-243 | BankingPolicyTest | longest pause ends and the same app has to leave first |
| TC-244 | BankingPolicyTest | switching banking apps does not extend the longest pause |
| TC-245 | BankingPolicyTest | resume now holds until the app has left |
| TC-246 | BankingPolicyTest | resume now without apause does nothing |
| TC-247 | BankingPolicyTest | quick switching is held until the app settles |
| TC-248 | BankingPolicyTest | the hold never keeps protection down when it must resume at once |
| TC-249 | ForegroundAppTest | newest resumed is in front |
| TC-250 | ForegroundAppTest | no news keeps the last answer |
| TC-251 | ForegroundAppTest | pausing the front clears it even when its start is long gone |
| TC-252 | ForegroundAppTest | a late report from another screen or app clears nothing |
| TC-253 | ForegroundAppTest | reading the same events twice changes nothing |

## Instrumented: `:app`

| ID | Class | Expected behaviour |
|---|---|---|
| TC-254 | AppFlowTest | onboarding then theme choice survives relaunch |
| TC-255 | AppFlowTest | open firewall edit arule and switch the mode |
| TC-256 | BankingTest | takes the vpn down and brings it back with dns only |
| TC-257 | BankingTest | takes the vpn down and brings it back with the firewall |
| TC-258 | BankingTest | resume now then amanual off is final |
| TC-259 | BankingTest | a pause during ahandover stays paused and resumes in the newest mode |
| TC-260 | BankingTest | a banking app pauses the kill switch too |
| TC-261 | BankingTest | losing usage access or turning the mode off resumes at once |
| TC-262 | BankingTest | a start with the app already open builds no tunnel first |
| TC-263 | FirewallTest | attributes every flow and enforces the policy |
| TC-264 | FirewallTest | keeps dns filtering and refuses dns to blocked apps |
| TC-265 | FirewallTest | offers only address families the network can reach |
| TC-266 | FirewallTest | answers traffic it cannot carry |
| TC-267 | FirewallTest | private dns hostname never bypasses the filter |
| TC-268 | FirewallTest | keeps the policy across network switches |
| TC-269 | FirewallTest | blocks open connections when the screen turns off |
| TC-270 | FirewallTest | keeps the rule when the app is reinstalled |
| TC-271 | FirewallTest | turning the firewall off brings back m1 |
| TC-272 | FirewallTest | stops cleanly when revoked |
| TC-273 | HandoverTest | switching the firewall never leaves the phone without the vpn |
| TC-274 | HandoverTest | rapid requests end in the newest mode |
| TC-275 | HandoverTest | turning off during ahandover stays off |
| TC-276 | HandoverTest | a blocked apps open connection does not carry on when the firewall comes on |
| TC-277 | HandoverTest | an open connection is reset at its next send when the firewall comes on |
| TC-278 | HandoverTest | an open connection ends promptly when the firewall goes off |
| TC-279 | HandoverTest | a handover keeps following whether the network is metered |
| TC-280 | KillSwitchTest | a broken dns only tunnel blocks everything until it is back |
| TC-281 | KillSwitchTest | a broken firewall tunnel blocks everything until it is back |
| TC-282 | KillSwitchTest | connections from before the failure stop |
| TC-283 | KillSwitchTest | never gives up while blocking |
| TC-284 | KillSwitchTest | alerts once after ten seconds and tries now |
| TC-285 | KillSwitchTest | with the switch off afailure blocks nothing |
| TC-286 | KillSwitchTest | turning protection off while blocked gives the internet back |
| TC-287 | KillSwitchTest | the switch can be changed while the tunnel is broken |
| TC-288 | KillSwitchTest | does not claim to block when it cannot |
| TC-289 | KillSwitchTest | blocks from the start until the first tunnel is up |
| TC-290 | KillSwitchTest | repeated failures leak nothing |
| TC-291 | ListUpdateJobTest | follows the settings |
| TC-292 | PrivacyTest | checks run again after afix |
| TC-293 | PrivacyTest | records each probes own uid in dns only mode |
| TC-294 | PrivacyTest | records each probes own uid in firewall mode |
| TC-295 | PrivacyTest | counts atracker list match under trackers |
| TC-296 | PrivacyTest | dashboard numbers equal the stored rows |
| TC-297 | PrivacyTest | stores nothing while activity is off |
| TC-298 | ProfilesTest | switching blocks an app at once without anew tunnel and survives arestart |
| TC-299 | ProfilesTest | a profile domain rule applies after switching |
| TC-300 | ProfilesTest | a schedule alarm switches the profile without anew tunnel |
| TC-301 | ProtectionTest | filters dns and leaves other traffic alone |
| TC-302 | ProtectionTest | survives network switch then stops when revoked |
| TC-303 | RewardTest | firewall off blocked load is explained and an allowance lifts it for every app |
| TC-304 | RewardTest | firewall on an allowance lifts it for that app only |
| TC-305 | RewardTest | a user block rule beats the allowance |
| TC-306 | RewardTest | nothing is stored with logging off and clear empties the ad tables |
| TC-307 | SpeedTest | counts adownload once without the firewall |
| TC-308 | SpeedTest | counts adownload once through the firewall |
| TC-309 | SpeedTest | shows in the notification only while on and the screen is on |

## Instrumented: `:core:data`

| ID | Class | Expected behaviour |
|---|---|---|
| TC-310 | BackupRepositoryTest | export then restore on afresh install |
| TC-311 | BackupRepositoryTest | restore replaces everything and keeps id one |
| TC-312 | BackupRepositoryTest | failure mid apply changes nothing |
| TC-313 | BackupRepositoryTest | malformed files change nothing |
| TC-314 | BackupRepositoryTest | encrypted export needs its password |
| TC-315 | FilterRepositoryTest | existing list is general and each list reports its category |
| TC-316 | FilterRepositoryTest | duplicate content is refused and overlap counts shared names |
| TC-317 | FilterRepositoryTest | rule notes follow the lists |
| TC-318 | FilterRepositoryTest | lists containing names enabled lists with the domain or aparent |
| TC-319 | FilterRepositoryTest | a list change compiles only its category and collectors share the sets |
| TC-320 | FilterRepositoryTest | profile switch rebuilds the filter with that profiles rules |
| TC-321 | FilterRepositoryTest | preset with failed download leaves no list |
| TC-322 | FilterRepositoryTest | presets are ha ge zi downloads with licence |
| TC-323 | FirewallDaoTest | insert and trim keeps newest5000 |
| TC-324 | FirewallDaoTest | insert and trim drops rows older than7 days |
| TC-325 | FirewallDaoTest | deleting profile cascades and profile1 stays |
| TC-326 | FirewallDaoTest | last active is one row per uid with max time |
| TC-327 | FirewallDaoTest | forget removes package in every profile |
| TC-328 | ListUpdaterTest | not modified only records the check |
| TC-329 | ListUpdaterTest | same content without validators compiles nothing |
| TC-330 | ListUpdaterTest | a changed list is installed with its validators |
| TC-331 | ListUpdaterTest | a failed update keeps the list and the filter |
| TC-332 | ListUpdaterTest | a shrunken list is refused until the user accepts it |
| TC-333 | ListUpdaterTest | exactly half is accepted |
| TC-334 | ListUpdaterTest | updates never overlap |
| TC-335 | ListUpdaterTest | the job pass skips disabled lists and files |
| TC-336 | MigrationTest | version1 rows survive and default profile is seeded |
| TC-337 | MigrationTest | version2 rows survive version3 |
| TC-338 | MigrationTest | version3 rows survive version4 |
| TC-339 | MigrationTest | version4 rows survive version5 |
| TC-340 | MigrationTest | version5 rows survive version6 |
| TC-341 | MigrationTest | version1 migrates to version6 in one run |
| TC-342 | MigrationTest | version6 rows survive version7 |
| TC-343 | MigrationTest | version1 migrates to version5 in one run |
| TC-344 | MigrationTest | version1 migrates to version3 in one run |
| TC-345 | MigrationTest | fresh install has default profile and blocklist |
| TC-346 | ProfileRepositoryTest | duplicate copies every row |
| TC-347 | ProfileRepositoryTest | deleting the active profile switches to default first and cascades |
| TC-348 | ProfileRepositoryTest | default cannot be deleted |
| TC-349 | ProfileRepositoryTest | missing active id falls back to default |
| TC-350 | ProfileRepositoryTest | create rename and order |
| TC-351 | RewardDaoTest | write inserts then updates and domains keep absolute counts |
| TC-352 | RewardDaoTest | an update of aremoved session inserts anew row |
| TC-353 | RewardDaoTest | trim drops old sessions and the oldest beyond the cap with their domains |
| TC-354 | RewardDaoTest | reads filter by app and time |
| TC-355 | RewardDaoTest | allowances and app choices round trip |
| TC-356 | RewardDaoTest | clear empties ad sessions but keeps allowances and app choices |
| TC-357 | ScheduleRepositoryTest | crud and live flag |
| TC-358 | ScheduleRepositoryTest | automation switches and amanual choice holds until the condition changes |
| TC-359 | ScheduleRepositoryTest | deleting the profile deletes its schedules |
| TC-360 | ScheduleRepositoryTest | apply switches without ahold and returns the next boundary |
| TC-361 | ScheduleRepositoryTest | no schedules means no alarm and no switch |
| TC-362 | ScheduleRepositoryTest | manual choice holds until the next boundary |
| TC-363 | StatDaoTest | counts add up across batches |
| TC-364 | StatDaoTest | counts add up across batches with the api29 fallback |
| TC-365 | StatDaoTest | trim drops days past the window and oldest days first |
| TC-366 | StatDaoTest | read models |
| TC-367 | StatDaoTest | clear activity empties every activity table |

## Instrumented: `:feature:filters`

| ID | Class | Expected behaviour |
|---|---|---|
| TC-368 | FiltersScreenTest | a restored list that never downloaded says so |
| TC-369 | FiltersScreenTest | a failed check says so and names the list in use |
| TC-370 | FiltersScreenTest | a refused download says the site refused |
| TC-371 | FiltersScreenTest | threat row is short and its sheet has the details |
| TC-372 | FiltersScreenTest | a download shows its percentage |
| TC-373 | FiltersScreenTest | a successful check is up to date and anever checked list says nothing |
| TC-374 | FiltersScreenTest | a shrunken list offers the smaller list only after confirming |
| TC-375 | FiltersScreenTest | automatic updates are off by default and show their choices when on |
| TC-376 | FiltersScreenTest | interval and wifi only report their choice |
| TC-377 | FiltersScreenTest | row shows its category |
| TC-378 | FiltersScreenTest | picked category goes with url and file |
| TC-379 | FiltersScreenTest | preset shows licence and source before adding |
| TC-380 | FiltersScreenTest | added preset is not offered again |
| TC-381 | FiltersScreenTest | browse lists opens the catalog |
| TC-382 | FiltersScreenTest | presets filter by type |
| TC-383 | FiltersScreenTest | overlap rule notes and duplicate message |

## Instrumented: `:feature:firewall`

| ID | Class | Expected behaviour |
|---|---|---|
| TC-384 | AccessibilityTest | row merges name state and actions into one node |
| TC-385 | AccessibilityTest | heading and polite banner in the light theme |
| TC-386 | AccessibilityTest | network rows are switches |
| TC-387 | AccessibilityTest | two hundred percent font keeps state visible |
| TC-388 | AppDetailScreenTest | switches show allowed and write block bits |
| TC-389 | AppDetailScreenTest | roaming is disabled while mobile is blocked |
| TC-390 | AppDetailScreenTest | following the default shows its bits and anew rule starts from them |
| TC-391 | AppDetailScreenTest | own rule can return to the default |
| TC-392 | AppDetailScreenTest | shared uid notice and conflict |
| TC-393 | AppDetailScreenTest | system uid has no controls |
| TC-394 | AppDetailScreenTest | recent connections and their empty states |
| TC-395 | AppDetailScreenTest | logging off says so |
| TC-396 | AppDetailScreenTest | uninstalled app says so |
| TC-397 | AutomationScreenTest | no rule says nothing is set |
| TC-398 | AutomationScreenTest | rule without signals says protection is off |
| TC-399 | DefaultsScreenTest | mode change confirms while running |
| TC-400 | DefaultsScreenTest | unsupported phone cannot turn the firewall on |
| TC-401 | DefaultsScreenTest | mode change is direct when protection is off |
| TC-402 | DefaultsScreenTest | defaults and unknown traffic |
| TC-403 | DefaultsScreenTest | links to the kill switch and the log |
| TC-404 | DefaultsScreenTest | about sheet shows every limit |
| TC-405 | FirewallScreenTest | loading shows progress then the list |
| TC-406 | FirewallScreenTest | rows state their effect in words |
| TC-407 | FirewallScreenTest | search matches label and package |
| TC-408 | FirewallScreenTest | empty search offers to clear |
| TC-409 | FirewallScreenTest | filters blocked and system |
| TC-410 | FirewallScreenTest | long press and custom action toggle blocking |
| TC-411 | FirewallScreenTest | firewall off offers turn on and warns about connections |
| TC-412 | FirewallScreenTest | not running says rules do not apply |
| TC-413 | FirewallScreenTest | orphans can be removed |
| TC-414 | ProfileChipTest | chip on the firewall screen switches from the sheet |
| TC-415 | ProfileChipTest | scoped list names the profile instead of the chip |
| TC-416 | ProfileChipTest | no chip before profiles load |
| TC-417 | ProfilesTest | list shows counts and switches with one notice |
| TC-418 | ProfilesTest | edit opens the editor |
| TC-419 | ProfilesTest | create from templates |
| TC-420 | ProfilesTest | rename |
| TC-421 | ProfilesTest | duplicate |
| TC-422 | ProfilesTest | deleting the active profile says it switches to default first |
| TC-423 | ProfilesTest | deleting an inactive profile can be cancelled |
| TC-424 | ProfilesTest | default cant be deleted |
| TC-425 | ProfilesTest | default for other apps app rules and domain rules |
| TC-426 | ProfilesTest | accessibility rows are radio buttons and grow at two hundred percent |
| TC-427 | ScheduleScreenTest | empty state with the lateness copy |
| TC-428 | ScheduleScreenTest | row reads as one switch and toggles enabled |
| TC-429 | ScheduleScreenTest | disabled row is off |
| TC-430 | ScheduleScreenTest | across midnight says next day |
| TC-431 | ScheduleScreenTest | add picks profile days and saves |
| TC-432 | ScheduleScreenTest | save needs aday |
| TC-433 | ScheduleScreenTest | save needs different times |
| TC-434 | ScheduleScreenTest | edit shows times and deletes |
| TC-435 | ScheduleScreenTest | two hundred percent font grows the row |

## Instrumented: `:feature:home`

| ID | Class | Expected behaviour |
|---|---|---|
| TC-436 | HomeScreenTest | blocked says so and offers aretry and away out |
| TC-437 | HomeScreenTest | starting says whether the internet is blocked meanwhile |
| TC-438 | HomeScreenTest | off under lockdown explains the missing internet |

## Instrumented: `:feature:network`

| ID | Class | Expected behaviour |
|---|---|---|
| TC-439 | NetworkScreensTest | no access offers only the settings page |
| TC-440 | NetworkScreensTest | usage lists apps and unattributed traffic |
| TC-441 | NetworkScreensTest | connections search and domain hint |
| TC-442 | NetworkScreensTest | dns only mode explains why there are no connections |
| TC-443 | NetworkScreensTest | gaps are named and rows open their screen |

## Instrumented: `:feature:onboarding`

| ID | Class | Expected behaviour |
|---|---|---|
| TC-444 | OnboardingScreenTest | four pages ending with what it asks for |

## Instrumented: `:feature:privacy`

| ID | Class | Expected behaviour |
|---|---|---|
| TC-445 | ChecksScreenTest | one row per check with state and detail |
| TC-446 | ChecksScreenTest | could not check means no score |
| TC-447 | ChecksScreenTest | all measured shows score |
| TC-448 | ChecksScreenTest | fix and run again call back |
| TC-449 | ChecksScreenTest | running disables run again and shows no numbers |
| TC-450 | ChecksScreenTest | scoring is explained in the tips |
| TC-451 | ChecksScreenTest | apps with their own dns have no button that leads nowhere |
| TC-452 | ChecksScreenTest | screenshots |
| TC-453 | DetailScreensTest | domain shows category verdict and apps |
| TC-454 | DetailScreensTest | domain actions say where they apply |
| TC-455 | DetailScreensTest | allowed domain offers block and no profile action without profile |
| TC-456 | DetailScreensTest | domain empty and off have no numbers |
| TC-457 | DetailScreensTest | domain activity off has no numbers |
| TC-458 | DetailScreensTest | app shows split shared and domains |
| TC-459 | DetailScreensTest | not recorded never guesses an app |
| TC-460 | DetailScreensTest | app empty has no numbers |
| TC-461 | PrivacyScreenTest | hero splits blocked by category with at least |
| TC-462 | PrivacyScreenTest | trackers show only tracker lists and open the domain |
| TC-463 | PrivacyScreenTest | apps show only recorded apps with trackers |
| TC-464 | PrivacyScreenTest | range chips call back |
| TC-465 | PrivacyScreenTest | empty state has no numbers |
| TC-466 | PrivacyScreenTest | no numbers check sees counts |
| TC-467 | PrivacyScreenTest | loading has no numbers |
| TC-468 | PrivacyScreenTest | activity off hides history but keeps live sections |
| TC-469 | PrivacyScreenTest | activity off alone has no numbers |
| TC-470 | PrivacyScreenTest | protection off with no data has no numbers |
| TC-471 | PrivacyScreenTest | checklist with could not check shows no score |
| TC-472 | PrivacyScreenTest | checks that could not run for one reason are one line |
| TC-473 | PrivacyScreenTest | failed check shows weight and fix |
| TC-474 | PrivacyScreenTest | headings and touch targets in light theme |
| TC-475 | PrivacyScreenTest | resident uids have their own names |

## Instrumented: `:feature:reward`

| ID | Class | Expected behaviour |
|---|---|---|
| TC-476 | RewardAppScreenTest | blocked state allows with default15 |
| TC-477 | RewardAppScreenTest | firewall off sheet warns first |
| TC-478 | RewardAppScreenTest | allowed state counts down with retry notice |
| TC-479 | RewardAppScreenTest | sessions show finding and confidence chip |
| TC-480 | RewardAppScreenTest | toggles report the new value |
| TC-481 | RewardAppScreenTest | user rule is named as never lifted |
| TC-482 | RewardAppScreenTest | screenshots |
| TC-483 | RewardLabScreenTest | each host shows role verdict and badge under its network |
| TC-484 | RewardLabScreenTest | picker offers any app and installed apps |
| TC-485 | RewardLabScreenTest | any app has no same as note and tips explain the limits |
| TC-486 | RewardLabScreenTest | a firewall blocked app says no ads load |
| TC-487 | RewardLabScreenTest | an app without allowance says it is the same as any app |
| TC-488 | RewardLabScreenTest | screenshots |
| TC-489 | RewardScreenTest | allowance counts down and ends |
| TC-490 | RewardScreenTest | firewall off says all apps |
| TC-491 | RewardScreenTest | activity is grouped by app newest first |
| TC-492 | RewardScreenTest | high confidence row offers allow through the sheet |
| TC-493 | RewardScreenTest | sheet with firewall on has no all apps text |
| TC-494 | RewardScreenTest | no allow for medium confidence |
| TC-495 | RewardScreenTest | no allow for an already allowed app |
| TC-496 | RewardScreenTest | not recorded row explains and never offers allow |
| TC-497 | RewardScreenTest | activity off links to settings |
| TC-498 | RewardScreenTest | empty |
| TC-499 | RewardScreenTest | loading shows nothing |
| TC-500 | RewardScreenTest | how and lab links |
| TC-501 | RewardScreenTest | how page says what ad zero cannot see |
| TC-502 | RewardScreenTest | countdown row keeps the name at200 percent font |
| TC-503 | RewardScreenTest | screenshots |
| TC-504 | RewardSessionScreenTest | facts come first |
| TC-505 | RewardSessionScreenTest | domains name their network count and source |
| TC-506 | RewardSessionScreenTest | inference is one sentence with aconfidence chip that opens the rules |
| TC-507 | RewardSessionScreenTest | unrecorded app is never guessed |
| TC-508 | RewardSessionScreenTest | never mentions areward or playback |
| TC-509 | RewardSessionScreenTest | loading shows only the title |
| TC-510 | RewardSessionScreenTest | screenshots |

## Instrumented: `:feature:settings`

| ID | Class | Expected behaviour |
|---|---|---|
| TC-511 | BackupSectionTest | export without password shows the warning first |
| TC-512 | BackupSectionTest | export with password needs it twice |
| TC-513 | BackupSectionTest | locked file asks for the password |
| TC-514 | BackupSectionTest | encrypted preview says the file is intact |
| TC-515 | BackupSectionTest | restore asks with asummary |
| TC-516 | BackupSectionTest | rejected file lists every problem |
| TC-517 | BackupSectionTest | restored names the files to import again |
| TC-518 | BankingScreenTest | starts off with no apps then turns on |
| TC-519 | BankingScreenTest | adds an app from the search and removes it |
| TC-520 | BankingScreenTest | removes an app and names one that is gone |
| TC-521 | BankingScreenTest | says what is missing |
| TC-522 | BankingScreenTest | shows the pause and sets the grace |
| TC-523 | EncryptedDnsScreenTest | shows health fallback in use and the check error |
| TC-524 | EncryptedDnsScreenTest | choosing apreset keeps adifferent fallback |
| TC-525 | KillSwitchScreenTest | the switch says what it is doing |
| TC-526 | KillSwitchScreenTest | androids setting is shown as it is and opens |
| TC-527 | KillSwitchScreenTest | warns about banking mode and unsupported phones |
| TC-528 | KillSwitchScreenTest | tips name the limit |
| TC-529 | TilesSectionTest | add buttons when android can ask else instructions |
| TC-530 | TilesSectionTest | instructions below android13 |

## Instrumented: `:firewall`

| ID | Class | Expected behaviour |
|---|---|---|
| TC-531 | NativeEngineTest | allowed tcp reaches the server through the engine |
| TC-532 | NativeEngineTest | refused tcp gets rst |
| TC-533 | NativeEngineTest | dns goes to the listener |
| TC-534 | NativeEngineTest | calls after close do nothing |
