import type { CareerField } from '@/api/common';

/**
 * What interviewers for a first job in each field commonly ask, with what a good answer covers. A question
 * with `when` is asked only for a job that names one of those things; one without is for every job in the field.
 */
export interface FieldQuestion {
  field: CareerField;
  when?: RegExp;
  ask: string;
  cover: string;
}

const q = (field: CareerField, when: RegExp | null, ask: string, cover: string): FieldQuestion =>
  when ? { field, when, ask, cover } : { field, ask, cover };

export const FIELD_QUESTIONS: readonly FieldQuestion[] = [
  // Tech
  q(
    'TECH',
    /\bjava\b(?!\s*script)/i,
    'What is the difference between an interface and an abstract class in Java?',
    'A class can implement many interfaces but extend only one class. An abstract class can hold fields and constructors; an interface says what a type can do.',
  ),
  q(
    'TECH',
    /\bjava\b(?!\s*script)/i,
    'How does a HashMap find a value?',
    'hashCode picks the bucket and equals finds the key in it, so two equal keys must have the same hash code.',
  ),
  q(
    'TECH',
    /\bspring\b/i,
    'What does dependency injection give you?',
    'Spring creates the objects and passes them in, so classes depend on interfaces and are easy to test with stand-ins.',
  ),
  q(
    'TECH',
    /\bsql\b|postgres|mysql|oracle|database/i,
    'What does a database index do, and when does it hurt?',
    'It makes reads that filter or sort on its columns faster. It takes space and makes every write a little slower.',
  ),
  q(
    'TECH',
    /\bsql\b|postgres|mysql|oracle|database/i,
    'What is the difference between an inner join and a left join?',
    'An inner join keeps only the rows with a match on both sides. A left join keeps every row of the first table, with nulls where nothing matched.',
  ),
  q(
    'TECH',
    /\bapis?\b|\brest(?:ful)?\b|back-?\s?end/i,
    'When do you use POST, and when PUT?',
    'PUT sets a thing at an address you know, and sending it twice changes nothing more. POST creates something or starts an action, so sending it twice can do it twice.',
  ),
  q(
    'TECH',
    /kafka|rabbitmq|message queue|event-driven/i,
    'Why put a queue between two services?',
    'The sender does not wait, work survives a short outage and busy moments are evened out. In return you handle messages that arrive twice or out of order.',
  ),
  q(
    'TECH',
    /docker|container|kubernetes/i,
    'What is the difference between an image and a container?',
    'An image is the packed app, which does not change. A container is one running copy of it, and there can be many.',
  ),
  q(
    'TECH',
    /javascript|typescript|front-?\s?end|node/i,
    'What is the event loop in JavaScript?',
    'JavaScript runs one thing at a time. Finished timers and requests wait in a queue until the current code is done, and promises go before timers.',
  ),
  q(
    'TECH',
    /\breact\b/i,
    'Why does a list in React need keys?',
    'So React can tell which item is which when the list changes. A position as the key goes wrong when items move.',
  ),
  q(
    'TECH',
    /front-?\s?end|\bcss\b|\bui\b/i,
    'How do you make a page work well on a slow phone?',
    'Send less code and smaller pictures, load what is out of sight later, and measure on a real phone before and after.',
  ),
  q(
    'TECH',
    /python/i,
    'What is the difference between a list and a tuple in Python?',
    'A list can change after it is made and a tuple cannot, so a tuple of fixed values can be a key in a dictionary.',
  ),
  q(
    'TECH',
    /machine learning|deep learning|\bml\b|\bai\b|data scien/i,
    'How do you notice a model is overfitting, and what do you do?',
    'It scores far better on its training data than on data it has not seen. Get more data, make the model simpler, add regularisation or stop training earlier.',
  ),
  q(
    'TECH',
    /machine learning|deep learning|\bml\b|\bai\b|data scien/i,
    'Which matters more, precision or recall?',
    'It depends on which mistake costs more. Missing an illness is worse than a second test; a wrongly blocked payment annoys a good customer.',
  ),
  q(
    'TECH',
    /\bllms?\b|\brag\b|generative|gen ?ai|prompt/i,
    'How do you keep a language model from making things up?',
    'Give it the sources to answer from, have it point to them, check the answer against them and measure it on a set of test questions. It lowers the risk but never removes it.',
  ),
  q(
    'TECH',
    /data anal|power bi|tableau|business intelligence/i,
    'Two reports show different numbers. What do you do?',
    'Compare what each one counts, its filters and its dates first. Then follow one record through both.',
  ),
  q(
    'TECH',
    /\bqa\b|quality assurance|\btest(?:er|ing)\b/i,
    'What belongs in a good bug report?',
    'The steps, what you expected, what happened, where and on which version, how often, and a picture or a log.',
  ),
  q(
    'TECH',
    /\bqa\b|automation test|selenium|cypress|playwright/i,
    'Which tests would you automate first?',
    'The ones run most often on the parts that matter most and change least. Leave a screen that changes every week for later.',
  ),
  q(
    'TECH',
    /\.net|\bc#/i,
    'What do async and await do in C#?',
    'They free the thread while it waits for a file or the network. They do not make the work itself faster.',
  ),
  q(
    'TECH',
    /android|kotlin/i,
    'What happens to a screen when an Android phone is turned?',
    'By default the activity is made again. What the person typed has to be kept, in a ViewModel or as saved state.',
  ),
  q(
    'TECH',
    /\bc\+\+|embedded|firmware/i,
    'What is the difference between stack and heap memory?',
    'The stack holds local values and frees them when the function ends. On the heap you decide when to free them, so they can leak.',
  ),
  q(
    'TECH',
    /network|security|soc\b|support|sysadmin|system admin/i,
    'What happens after you type a web address and press Enter?',
    'The name is looked up (DNS), a connection is opened (TCP), it is encrypted (TLS), the page is asked for (HTTP) and the browser draws it.',
  ),
  q(
    'TECH',
    /devops|cloud|\baws\b|azure|site reliab/i,
    'A release breaks the app. What do you do first?',
    'Go back to the last version that worked, then look for the cause. That only works if database changes still fit the older version.',
  ),
  q(
    'TECH',
    null,
    'Walk me through a bug that took you a long time.',
    'What you saw, how you narrowed it down, what caused it and what stops it from coming back.',
  ),
  q(
    'TECH',
    null,
    'What do you check before you hand over your code?',
    'That it runs, that the tests cover the odd cases too, and that you have read your own changes line by line.',
  ),

  // Finance
  q(
    'FINANCE',
    null,
    'How do the three financial statements fit together?',
    'Net income goes into retained earnings on the balance sheet and is where the cash flow statement starts. The cash it ends with is the cash on the balance sheet.',
  ),
  q(
    'FINANCE',
    /account|ledger|bookkeep|payable|receivable/i,
    'What is the difference between accrual and cash accounting?',
    'Accrual records income when it is earned and costs when they arise, whenever the money moves. Cash accounting waits for the money.',
  ),
  q(
    'FINANCE',
    /account|ledger|bookkeep|payable|receivable/i,
    'How do you reconcile a bank account?',
    'Compare the ledger with the statement, list what is only a matter of timing, such as cheques not yet cashed, and correct the rest with entries.',
  ),
  q(
    'FINANCE',
    /account|financial report|ifrs|\bgaap\b/i,
    'What does depreciation do to the statements?',
    'It lowers profit and the value of the asset, but no cash leaves. That is why it is added back in the cash flow from operations.',
  ),
  q(
    'FINANCE',
    /ifrs|financial report|audit/i,
    'When does a company record revenue under IFRS 15?',
    'When the customer gets control of the goods or the service. The steps are the contract, what was promised, the price, how it is split, and when each part is delivered.',
  ),
  q(
    'FINANCE',
    /audit|assurance/i,
    'What is materiality in an audit?',
    'The size at which a mistake could change what a reader of the statements decides. It sets how much gets tested.',
  ),
  q(
    'FINANCE',
    /audit|assurance|internal control/i,
    'What do you do when a number does not match its papers?',
    'Check your own work first, ask the client for the missing paper, write down what you found and tell your senior before you decide anything.',
  ),
  q(
    'FINANCE',
    /analy|investment|valuation|equity|corporate finance|fp&a/i,
    'How would you work out what a company is worth?',
    'Discount the cash it is expected to make, compare it with similar listed companies, and look at past deals. Say which fits this company and why.',
  ),
  q(
    'FINANCE',
    /analy|account|treasury|fp&a|controll/i,
    'Profit is up but cash is down. How can that be?',
    'Customers have not paid yet, stock grew, suppliers were paid sooner, or money went into equipment or paying back a loan.',
  ),
  q(
    'FINANCE',
    /budget|fp&a|planning|controll|cost/i,
    'Costs came in 10% over budget. What do you do?',
    'Find the few lines behind most of it, split price from quantity and timing, ask the people who own them, and update the forecast.',
  ),
  q(
    'FINANCE',
    /credit|\bbank|loan|risk/i,
    'What do you look at before lending to a company?',
    'Whether its cash can pay the loan back, what it owes already, what it can offer as security, who runs it and how its industry is doing.',
  ),
  q(
    'FINANCE',
    /treasury|cash/i,
    'How do you forecast cash for next month?',
    'Start from today’s balance, add what customers should pay and take off what is due, week by week. Then compare it with what really happened.',
  ),
  q(
    'FINANCE',
    /\btax\b|\bvat\b/i,
    'How does VAT work for a company?',
    'It adds VAT to its sales, takes off the VAT it paid on what it bought, and pays the tax authority the difference.',
  ),
  q(
    'FINANCE',
    /excel|spreadsheet/i,
    'Which Excel functions do you use most?',
    'Name three with a task for each: a lookup such as XLOOKUP, SUMIFS and pivot tables are the usual ones.',
  ),
  q(
    'FINANCE',
    null,
    'How do you make sure your numbers are right?',
    'Totals that must agree, a comparison with last month, a check on anything that moved a lot, and a second pair of eyes for what matters.',
  ),

  // Business
  q(
    'BUSINESS',
    null,
    'Everything is urgent today. What do you do first?',
    'What costs most if it is late, and what other people are waiting for. Tell the rest early when they will get theirs.',
  ),
  q(
    'BUSINESS',
    null,
    'Tell me about a time you got someone to change their mind.',
    'What they wanted and why, what you showed them, and how it ended. Say it fairly about the other person.',
  ),
  q(
    'BUSINESS',
    /marketing|campaign|social media|brand/i,
    'How would you know whether a campaign worked?',
    'By a goal set before it starts, what each new customer or lead cost, and how that compares with a time or a group without it.',
  ),
  q(
    'BUSINESS',
    /marketing|content|social media/i,
    'How would you choose where to advertise our product?',
    'Start from who buys it and where they already look, try two places with a small budget, and move the money to the one that sells.',
  ),
  q(
    'BUSINESS',
    /\bsales\b|account executive|business development/i,
    'A customer says it is too expensive. What do you say?',
    'Ask what they compare it with, and what the problem costs them today. Offer less for less before you offer a discount.',
  ),
  q(
    'BUSINESS',
    /recruit|talent|\bhr\b|human resources/i,
    'How would you fill a role faster?',
    'Agree with the manager on what is really required, measure how long each step takes, and fix the slowest one.',
  ),
  q(
    'BUSINESS',
    /\bhr\b|human resources|people operations/i,
    'Someone complains to you about their manager. What do you do?',
    'Listen, write down the facts, say honestly what you can and cannot keep to yourself, and follow the company’s process.',
  ),
  q(
    'BUSINESS',
    /supply chain|procurement|purchas|logistics|sourcing/i,
    'A supplier will be two weeks late. What do you do?',
    'See what stock covers and which orders it hits, tell those people, and ask for part of it sooner or from someone else.',
  ),
  q(
    'BUSINESS',
    /supply chain|inventory|warehouse|demand|planning/i,
    'What is safety stock for?',
    'It covers days when demand is higher or a delivery is late. More of it means fewer gaps, but it ties up cash and space.',
  ),
  q(
    'BUSINESS',
    /business analy|product (?:owner|manager)|requirements/i,
    'How do you find out what people really need?',
    'Watch them work, ask why until you reach the reason, write it as an example and have them confirm it.',
  ),
  q(
    'BUSINESS',
    /project|operations|coordinat/i,
    'A project is running late. What do you do?',
    'Find the tasks that decide the end date, tell people early, and give them a choice: less work, more hands or a later date.',
  ),
  q(
    'BUSINESS',
    /customer (?:service|support|success|care)|call cent/i,
    'How do you handle an angry customer?',
    'Let them finish, say the problem back in your own words, say what you will do and by when, and then do it.',
  ),
  q(
    'BUSINESS',
    /excel|power bi|report/i,
    'How do you turn a table of numbers into a decision?',
    'Say the question first, show the one comparison that answers it, and end with what you would do.',
  ),

  // Mechatronics and automation
  q(
    'MECHATRONICS',
    null,
    'A machine has stopped. How do you find out why?',
    'Make it safe first. Then check the simple things: power, alarms, sensors and what changed last. Narrow it down half by half, and write down the cause.',
  ),
  q(
    'MECHATRONICS',
    null,
    'Tell me about something you built that did not work at first.',
    'What it was meant to do, how you found the fault, what you changed and how you tested it afterwards.',
  ),
  q(
    'MECHATRONICS',
    /\bplcs?\b|automation|siemens|allen[- ]bradley|scada/i,
    'What happens in one PLC scan?',
    'It reads the inputs, runs the program and writes the outputs, over and over. A pulse shorter than one scan can be missed.',
  ),
  q(
    'MECHATRONICS',
    /\bplcs?\b|automation|electrical|safety/i,
    'Why is an emergency stop wired as normally closed?',
    'Because a broken wire then stops the machine. Wired the other way, the fault would only show when someone needed the button.',
  ),
  q(
    'MECHATRONICS',
    /\bpid\b|control (?:system|engineer|loop)|automation/i,
    'What do the three parts of a PID controller do?',
    'P acts on the error now, I removes the small error that stays, and D slows down fast changes. Too much I or P makes it swing.',
  ),
  q(
    'MECHATRONICS',
    /solidworks|autocad|\bcad\b|design|inventor|catia/i,
    'How do you decide on the tolerances of a part?',
    'From what the part has to do and what it fits into. Tighter costs more, so only the dimensions that matter get a tight one.',
  ),
  q(
    'MECHATRONICS',
    /mechanical|design|manufactur/i,
    'How do you choose a material for a part?',
    'The load, heat and moisture it faces, its weight, how it will be made and what it costs.',
  ),
  q(
    'MECHATRONICS',
    /maintenance|reliability|plant/i,
    'What is the difference between preventive and predictive maintenance?',
    'Preventive goes by the calendar or running hours. Predictive goes by measurements such as vibration or heat, and acts when they change.',
  ),
  q(
    'MECHATRONICS',
    /electrical|panel|wiring|power/i,
    'What is the difference between a contactor and a circuit breaker?',
    'A contactor switches a load on and off in normal use. A breaker cuts the circuit when too much current flows.',
  ),
  q(
    'MECHATRONICS',
    /motor|servo|robot|motion|drive/i,
    'When would you use a stepper motor, and when a servo?',
    'A stepper is simple and holds its position without a sensor at low speed. A servo measures where it is, so it suits higher speeds and loads that change.',
  ),
  q(
    'MECHATRONICS',
    /sensor|automation|instrument/i,
    'Inductive or photoelectric sensor: how do you choose?',
    'An inductive one sees only metal, up close, and copes with dirt. A photoelectric one sees most things from further away but needs a clean lens.',
  ),
  q(
    'MECHATRONICS',
    /production|process|lean|manufactur/i,
    'How would you shorten a changeover on a line?',
    'Do every step you can while the line still runs, keep the tools at hand and use set positions in place of adjusting.',
  ),
  q(
    'MECHATRONICS',
    /quality|inspection/i,
    'A batch fails its inspection. What do you do?',
    'Hold it, check the measurement itself, find which other batches share the cause, and fix that before the next run.',
  ),
  q(
    'MECHATRONICS',
    /arduino|embedded|microcontroller|electronic/i,
    'Why does one press of a button sometimes read as several?',
    'The contacts bounce for a few milliseconds. Wait until the signal is steady in the code, or smooth it with a capacitor.',
  ),
];
